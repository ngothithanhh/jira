package com.example.jira.service.impl;

import com.example.jira.enums.EntityType;

import com.example.jira.dto.issue.CreateIssueRequest;
import com.example.jira.dto.issue.IssueResponse;
import com.example.jira.dto.issue.UpdateIssueRequest;
import com.example.jira.entity.*;
import com.example.jira.mapper.IssueMapper;
import com.example.jira.repository.*;
import com.example.jira.security.ProjectSecurity;
import com.example.jira.service.IssueService;
import com.example.jira.service.NotificationService;
import com.example.jira.enums.NotificationType;
import com.example.jira.enums.PermissionName;
import com.example.jira.enums.StatusCategory;
import com.example.jira.ultils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class IssueServiceImpl implements IssueService {
    private final com.example.jira.service.AuditLogService audit;
    private final ProjectSecurity projectSecurity;
    private final ProjectRepository projectRepository;
    private final IssueTypeRepository issueTypeRepository;
    private final IssueRepository issueRepository;
    private final UserRepository userRepository;
    private final IssueStatusRepository issueStatusRepository;
    private final ProjectMemberRepository projectMemberRepository;
    private final IssueTransitionRepository issueTransitionRepository;
    private final NotificationService notificationService;
    private final ProjectWorkflowRuleRepository workflowRuleRepository;
    private final jakarta.persistence.EntityManager entityManager;
    private final BoardWipPolicy boardWipPolicy;
    private final SprintMetricsService metrics;
    private final SprintRepository sprintRepository;
    private final com.example.jira.service.SprintService sprintService;

    /**
     * Dùng khi người dùng tạo issue; projectId, issueTypeId và parentIssueId là ID DB từ request.
     * Giữ kiểm quyền CREATE_ISSUE, sau đó khóa bản ghi projects cho đến khi transaction kết thúc.
     * Loại issue lấy từ danh mục chung issue_types; không cần gán vào project. Issue cha phải cùng project.
     * assigneeId là users.user_id trong project, sprintId là sprints.sprint_id cùng project; cả hai có thể bỏ trống.
     * Phân công cần EDIT_ISSUE, tạo vào sprint cần MANAGE_SPRINT. Kiểm lại quyền sau khóa rồi mới ghi dữ liệu.
     * Reporter là user đang đăng nhập, không lấy từ request; trạng thái đầu là TO_DO có statusId nhỏ nhất.
     * Chỉ sau khi đủ điều kiện mới đọc MAX(issue_number)/projects.issue_sequence, cấp số/mã và lưu cùng transaction.
     * Ví dụ hai lượt tạo trong P10 cùng chờ khóa project 10: lượt sau đọc counter sau khi lượt trước commit.
     * Lỗi làm rollback và nhả khóa; không tự retry. Unique ở DB là lớp chặn trùng bổ sung.
     */
    @Override
    @Transactional
    public IssueResponse createIssue(CreateIssueRequest request) {
        // Không coi 0/âm là bỏ trống: chặn ID giả trước khi đọc dữ liệu hoặc cấp số issue.
        validateOptionalCreateId(request.getAssigneeId(), "Người phụ trách");
        validateOptionalCreateId(request.getSprintId(), "Sprint");
        // Chặn người không có quyền trước khi lấy khóa và đọc cấu hình tạo issue.
        if (!projectSecurity.hasPermission(request.getProjectId(), PermissionName.CREATE_ISSUE)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền tạo công việc trong dự án này!");
        }
        if (request.getAssigneeId() != null) projectSecurity.requirePermission(request.getProjectId(), PermissionName.EDIT_ISSUE);
        if (request.getSprintId() != null) projectSecurity.requirePermission(request.getProjectId(), PermissionName.MANAGE_SPRINT);

        // Khóa project thay vì khóa issue để cả project chưa có issue cũng cấp số tuần tự được.
        Project project = projectRepository.findByIdForUpdate(request.getProjectId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy dự án!"));
        // Membership có thể vừa bị gỡ/đổi role lúc chờ khóa; làm mới trước kiểm toàn bộ quyền của request.
        projectSecurity.requirePermissionAfterProjectLock(project, PermissionName.CREATE_ISSUE, entityManager);
        if (request.getAssigneeId() != null) projectSecurity.requirePermission(project.getProjectId(), PermissionName.EDIT_ISSUE);
        if (request.getSprintId() != null) projectSecurity.requirePermission(project.getProjectId(), PermissionName.MANAGE_SPRINT);
        validateCreateSprint(project.getProjectId(), request.getSprintId());
        Issue issue = new Issue();
        issue.setProject(project);
        issue.setAssignee(createAssignee(project.getProjectId(), request.getAssigneeId()));

        // issueTypeId là ID danh mục chung do người dùng chọn; FE chọn sẵn Task, BE vẫn kiểm ID tồn tại.
        IssueType issueType = issueTypeRepository.findById(request.getIssueTypeId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy loại công việc!"));
        issue.setIssueType(issueType);
        issue.setSummary(request.getSummary());
        issue.setDescription(request.getDescription());
        issue.setPriority(request.getPriority());

        // parentIssueId là ID issues, không phải số issue trong project; cha khác project bị từ chối trước khi lưu.
        if (request.getParentIssueId() != null) {
            Issue parentIssue = issueRepository.findById(request.getParentIssueId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy công việc cha!"));
            if (parentIssue.getProject() == null || parentIssue.getProject().getProjectId() != project.getProjectId()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Công việc cha phải thuộc cùng dự án!");
            }
            issue.setParentIssue(parentIssue);
        }

        // Lấy reporter từ danh tính đã xác thực; user không còn tồn tại thì dừng, chưa ghi issue.
        int userId = SecurityUtils.getCurrentUserId();
        User reporter = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Lỗi xác thực người dùng!"));
        issue.setReporter(reporter);

        // ID 1 không bảo đảm là trạng thái đầu. Chọn TO_DO đầu tiên theo ID để kết quả ổn định.
        IssueStatus defaultStatus = issueStatusRepository.findAll(Sort.by("statusId")).stream()
                .filter(status -> status.getStatusCategory() == StatusCategory.TO_DO)
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Chưa cấu hình trạng thái TO_DO trong hệ thống!"));
        issue.setStatus(defaultStatus);
        // Cột TO_DO cũng có thể giới hạn WIP; issue mới chưa có ID nên dùng 0 để không loại việc đang tồn tại.
        boardWipPolicy.validate(project.getProjectId(),defaultStatus.getStatusId(),0);

        // Khóa project vẫn được giữ từ trước MAX đến hết commit; DB unique chặn các bên ghi không lấy khóa.
        int maxIssueNumber = issueRepository.findMaxIssueNumberByProjectId(project.getProjectId()).orElse(0);
        // Counter của project giữ số đã cấp kể cả issue cuối đã xóa; MAX hỗ trợ dữ liệu có trước migration.
        int lastNumber = Math.max(project.getIssueSequence(),maxIssueNumber);
        if (lastNumber == Integer.MAX_VALUE) throw new ResponseStatusException(HttpStatus.CONFLICT,"Dự án đã dùng hết dải số issue");
        int nextIssueNumber = lastNumber + 1;
        project.setIssueSequence(nextIssueNumber);
        issue.setIssueNumber(nextIssueNumber);
        issue.setIssueKey(project.getProjectKey() + "-" + nextIssueNumber);
        issue.setCreatedAt(LocalDateTime.now());
        issue.setUpdatedAt(LocalDateTime.now());
        issue.setStoryPoints(0);

        // Lưu issue rồi map response trong transaction; lỗi lưu/map đều rollback, không trả kết quả tạo dở.
        saveResponse(issue);
        // Lưu phạm vi project cùng thay đổi nghiệp vụ; lỗi audit làm rollback, không tự retry.
        audit.logProjectAction("CREATE_ISSUE",EntityType.ISSUE,issue.getIssueId(),project.getProjectId(),"Tạo issue: "+issue.getIssueKey());
        // Issue đã có ID sau flush. Thông báo/audit vẫn cùng transaction, lỗi ở bước sau rollback cả issue và counter.
        if (request.getAssigneeId() != null) {
            String actorName = reporter.getFullName() == null ? reporter.getUserName() : reporter.getFullName();
            notificationService.sendNotification(request.getAssigneeId(), issue.getIssueId(), userId, NotificationType.ISSUE_ASSIGNED,
                    actorName + " đã giao công việc " + issue.getIssueKey() + " cho bạn.");
            audit.logProjectAction("ASSIGN_ISSUE",EntityType.ISSUE,issue.getIssueId(),project.getProjectId(),"Người nhận ID: null → "+request.getAssigneeId());
        }
        // Dùng lại luồng thêm sprint để giữ rank, audit và snapshot ACTIVE đúng quy tắc cũ; REQUIRED tham gia transaction tạo.
        if (request.getSprintId() != null) sprintService.addIssueToSprint(request.getSprintId(), issue.getIssueId());
        entityManager.flush();
        return IssueMapper.toResponse(issue);
    }

    /** ID tùy chọn của form tạo: null là không chọn; số không dương trả400, chưa đọc/ghi DB. */
    private void validateOptionalCreateId(Integer id, String label) {
        if (id != null && id <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + " không hợp lệ");
    }

    /** Đang giữ khóa project; kiểm sprints.sprint_id thuộc project đang tạo trước khi cấp số/lưu issue. */
    private void validateCreateSprint(int projectId, Integer sprintId) {
        if (sprintId == null) return;
        Sprint sprint = sprintRepository.findById(sprintId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy sprint"));
        if (sprint.getProject().getProjectId() != projectId)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sprint phải thuộc cùng dự án");
        // Đóng sprint dùng cùng khóa project. Refresh bỏ state đã đọc cũ, không cho tạo vào lịch sử CLOSED.
        entityManager.refresh(sprint);
        if (sprint.getState() != com.example.jira.enums.SprintState.FUTURE && sprint.getState() != com.example.jira.enums.SprintState.ACTIVE)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Sprint đã đóng hoặc không còn nhận công việc");
    }

    /** assigneeId là users.user_id; project lock giữ membership ổn định, user lock ngăn khóa tài khoản giữa kiểm tra và commit. */
    private User createAssignee(int projectId, Integer assigneeId) {
        if (assigneeId == null) return null;
        projectMemberRepository.findByProject_ProjectIdAndUser_UserId(projectId, assigneeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Người phụ trách không còn thuộc dự án"));
        User user = userRepository.findByIdForUpdate(assigneeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không tìm thấy người phụ trách"));
        entityManager.refresh(user);
        if (!user.isEnabled()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Người phụ trách đã bị khóa");
        return user;
    }

    /**
     * Dùng khi sửa nội dung issue; issueId là khóa issues trên URL, request chứa các trường muốn đổi.
     * Đọc issue để lấy ID project và giữ kiểm quyền EDIT_ISSUE trước khi sửa dữ liệu.
     * Khóa project rồi refresh issue trước khi sửa để dùng chung thứ tự khóa với backlog/sprint.
     * Chỉ ghi trường khác null và updated_at; version giữ lớp phát hiện bên ghi ngoài khóa project.
     * Lưu và map response trong một transaction; lỗi rollback, lỗi optimistic được xử lý ở tầng HTTP chung.
     */
    @Override
    @Transactional
    public IssueResponse updateIssue(int issueId, UpdateIssueRequest request) {
        // Estimate âm không có nghĩa trong Scrum; chặn trước khi đọc/ghi để report mới không phát sinh số âm.
        if (request.getStoryPoints() != null && request.getStoryPoints() < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Story points không được âm");
        // Issue không tồn tại trả 404; người không có quyền trên project của issue trả 403.
        Issue issue = issueRepository.findById(issueId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy công việc!"));
        if (!projectSecurity.hasPermission(issue.getProject().getProjectId(), PermissionName.EDIT_ISSUE)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền chỉnh sửa công việc này!");
        }

        // Chờ cùng khóa với reorder; đọc lại entity sau khi lượt trước commit, rồi mới cập nhật từng phần.
        lockAndRefresh(issue);
        // Chỉ ghi audit khi nội dung thực sự khác; request lặp giữ hành vi lưu/metrics cũ.
        boolean changed = request.getSummary()!=null && !java.util.Objects.equals(request.getSummary(),issue.getSummary())
                || request.getDescription()!=null && !java.util.Objects.equals(request.getDescription(),issue.getDescription())
                || request.getPriority()!=null && !java.util.Objects.equals(request.getPriority(),issue.getPriority())
                || request.getStoryPoints()!=null && !java.util.Objects.equals(request.getStoryPoints(),issue.getStoryPoints());
        if (request.getSummary() != null) issue.setSummary(request.getSummary());
        if (request.getDescription() != null) issue.setDescription(request.getDescription());
        if (request.getPriority() != null) issue.setPriority(request.getPriority());
        if (request.getStoryPoints() != null) issue.setStoryPoints(request.getStoryPoints());
        issue.setUpdatedAt(LocalDateTime.now());
        IssueResponse response = saveResponse(issue);
        // Estimate thay đổi ảnh hưởng burndown ACTIVE; các trường nội dung khác không tạo điểm report thừa.
        if (request.getStoryPoints() != null) metrics.captureActiveProject(issue.getProject().getProjectId());
        if (changed) {
        // Lưu phạm vi project cùng thay đổi nghiệp vụ; lỗi audit làm rollback, không tự retry.
        audit.logProjectAction("UPDATE_ISSUE",EntityType.ISSUE,issueId,issue.getProject().getProjectId(),"Cập nhật issue: "+issue.getIssueKey());
        }
        return response;
    }

    /**
     * Dùng khi giao/bỏ giao issue; issueId là ID issues, assigneeId là ID users từ request hoặc null.
     * Giữ EDIT_ISSUE theo project của issue; user nhận phải có bản ghi project_members cùng project.
     * Null chỉ xóa assignee, không gửi thông báo. Có user nhận thì giữ cách gửi thông báo giao việc hiện tại.
     * Ghi assignee/updated_at và notification DB trong cùng transaction REQUIRED với NotificationService.
     * Nếu lưu issue, notification hoặc kiểm version lỗi thì rollback cả hai, không tự retry hay thêm chống trùng mới.
     */
    @Override
    @Transactional
    public IssueResponse assignIssue(int issueId, Integer assigneeId) {
        // Không cho thay đổi người nhận khi issue không tồn tại hoặc người gọi thiếu quyền sửa.
        Issue issue = issueRepository.findById(issueId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy công việc!"));
        if (!projectSecurity.hasPermission(issue.getProject().getProjectId(), PermissionName.EDIT_ISSUE)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền gán công việc này!");
        }

        // Dùng chung khóa project với backlog và trạng thái; refresh bỏ dữ liệu đọc trước khi chờ khóa.
        lockAndRefresh(issue);
        // Cặp project/user bảo đảm người nhận thuộc dự án của issue, không chỉ tồn tại trong bảng users.
        Integer previousAssignee = issue.getAssignee()==null?null:issue.getAssignee().getUserId();
        if (assigneeId == null) {
            issue.setAssignee(null);
        } else {
            ProjectMember member = projectMemberRepository.findByProject_ProjectIdAndUser_UserId(issue.getProject().getProjectId(), assigneeId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Người dùng này không thuộc dự án, không thể gán task!"));
            issue.setAssignee(member.getUser());

            // Actor là người đăng nhập; thông báo DB tham gia transaction này và chưa commit riêng.
            int actorId = SecurityUtils.getCurrentUserId();
            User actor = userRepository.findById(actorId).orElse(null);
            String actorName = actor != null ? actor.getFullName() : "Hệ thống";
            String message = actorName + " đã giao công việc " + issue.getIssueKey() + " cho bạn.";
            notificationService.sendNotification(assigneeId, issueId, actorId, NotificationType.ISSUE_ASSIGNED, message);
        }

        // Version của issue chặn hai lượt cùng ghi trên một phiên bản; lỗi sẽ rollback cả thông báo đã tạo.
        issue.setUpdatedAt(LocalDateTime.now());
        IssueResponse response = saveResponse(issue);
        if (!java.util.Objects.equals(previousAssignee,assigneeId)) {
        // Lưu phạm vi project cùng thay đổi nghiệp vụ; lỗi audit làm rollback, không tự retry.
        audit.logProjectAction("ASSIGN_ISSUE",EntityType.ISSUE,issueId,issue.getProject().getProjectId(),"Người nhận ID: "+previousAssignee+" → "+assigneeId);
        }
        return response;
    }

    /**
     * Dùng khi chuyển trạng thái; issueId là ID issues, statusId là ID issue_statuses đích từ request.
     * Giữ EDIT_ISSUE và kiểm project/nguồn/đích trong project_workflow_rules trước khi ghi.
     * Gửi lại trạng thái hiện tại trả ngay, không ghi lịch sử/thông báo; không coi đây là chống trùng mọi request.
     * Lưu issue_transitions (issue, nguồn, đích, user, thời điểm), rồi đổi issues.status/updated_at và tạo notification.
     * Cả ba loại bản ghi dùng chung transaction; lỗi notification hoặc version làm rollback toàn bộ.
     * Khóa project rồi refresh trước kiểm workflow: hai lượt cùng project xử lý trên trạng thái đã commit mới nhất.
     * Version vẫn chặn bên ghi không dùng khóa; không tự retry lỗi.
     */
    @Override
    @Transactional
    public IssueResponse changeIssueStatus(int issueId, int statusId) {
        // Phải tìm issue và kiểm quyền theo project của chính issue trước khi đọc trạng thái đích.
        Issue issue = issueRepository.findById(issueId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy công việc!"));
        if (!projectSecurity.hasPermission(issue.getProject().getProjectId(), PermissionName.EDIT_ISSUE)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền thay đổi trạng thái công việc này!");
        }
        // Trạng thái quyết định scope product backlog; phải khóa chung trước kiểm tra hoặc thay đổi status.
        lockAndRefresh(issue);
        // Chờ khóa có thể gặp membership bị gỡ; kiểm lại quyền trước cả nhánh giữ nguyên trạng thái.
        projectSecurity.requirePermissionAfterProjectLock(issue.getProject(),PermissionName.EDIT_ISSUE,entityManager);
        IssueStatus toStatus = issueStatusRepository.findById(statusId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Trạng thái không hợp lệ!"));

        // Trạng thái không đổi không phát sinh lịch sử; trạng thái mới phải có cạnh workflow cho phép.
        if (issue.getStatus() != null && issue.getStatus().getStatusId() == statusId) {
            return IssueMapper.toResponse(issue);
        }
        // Sau khi chờ khóa, đọc lại quyền trên project thật của issue; rule của project khác không cấp quyền chuyển.
        if (issue.getStatus() == null || !workflowRuleRepository.existsByProject_ProjectIdAndFromStatus_StatusIdAndToStatus_StatusId(issue.getProject().getProjectId(),issue.getStatus().getStatusId(), statusId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chuyển đổi trạng thái không hợp lệ theo quy trình (Workflow)!");
        }
        // Dùng chung chính sách WIP với kéo board để đổi status trực tiếp không đi vòng giới hạn cột.
        boardWipPolicy.validate(issue.getProject().getProjectId(),statusId,issueId);

        // Lưu nguồn trước khi thay issue.status để lịch sử giữ đúng cặp trạng thái và người thao tác.
        IssueTransition transition = new IssueTransition();
        transition.setIssue(issue);
        transition.setFromStatus(issue.getStatus());
        transition.setToStatus(toStatus);
        int userId = SecurityUtils.getCurrentUserId();
        User currentUser = userRepository.findById(userId).orElse(null);
        transition.setUser(currentUser);
        transition.setTransitionedAt(LocalDateTime.now());
        issueTransitionRepository.save(transition);

        // Lịch sử vừa lưu chưa commit riêng; lỗi khi đổi issue hoặc gửi thông báo sẽ rollback cùng lịch sử.
        issue.setStatus(toStatus);
        issue.setUpdatedAt(LocalDateTime.now());
        Issue savedIssue = issueRepository.save(issue);

        // Giữ nội dung và người gửi thông báo hiện tại, không gọi dịch vụ ngoài hay thêm retry.
        int actorId = SecurityUtils.getCurrentUserId();
        User actor = userRepository.findById(actorId).orElse(null);
        String actorName = actor != null ? actor.getFullName() : "Hệ thống";
        String message = actorName + " đã cập nhật trạng thái công việc " + issue.getIssueKey() + " thành " + toStatus.getStatusName() + ".";

        // Bỏ actor; reporter và assignee trùng user chỉ nhận một thông báo như luồng cũ.
        if (issue.getReporter() != null && issue.getReporter().getUserId() != actorId) {
            notificationService.sendNotification(issue.getReporter().getUserId(), issueId, actorId, NotificationType.ISSUE_STATUS_CHANGED, message);
        }
        if (issue.getAssignee() != null && issue.getAssignee().getUserId() != actorId &&
           (issue.getReporter() == null || issue.getReporter().getUserId() != issue.getAssignee().getUserId())) {
            notificationService.sendNotification(issue.getAssignee().getUserId(), issueId, actorId, NotificationType.ISSUE_STATUS_CHANGED, message);
        }
        // Flush trước mapper để version trả cho client khớp bản ghi vừa cập nhật trong transaction này.
        entityManager.flush();
        // Status quyết định remaining points; snapshot cùng transaction để lỗi không để lịch sử/report lệch nhau.
        metrics.captureActiveProject(issue.getProject().getProjectId());

        // Lưu phạm vi project cùng thay đổi nghiệp vụ; lỗi audit làm rollback, không tự retry.
        audit.logProjectAction("CHANGE_STATUS",EntityType.ISSUE,issueId,issue.getProject().getProjectId(),"Trạng thái ID: "+transition.getFromStatus().getStatusId()+" → "+statusId);
        return IssueMapper.toResponse(savedIssue);
    }

    /**
     * Dùng khi đọc danh sách theo projectId trên URL; giữ kiểm quyền VIEW_PROJECT trước truy vấn issues.
     * Chỉ đọc issue thuộc project đó rồi map response; thiếu quyền trả 403, không ghi DB.
     */
    @Override
    public List<IssueResponse> getIssuesByProject(int projectId) {
        // Kiểm quyền xem trước để người ngoài không đọc được danh sách issue của project.
        if (!projectSecurity.hasPermission(projectId, PermissionName.VIEW_PROJECT)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền xem dự án này!");
        }
        List<Issue> issues = issueRepository.findByProject_ProjectId(projectId);
        return issues.stream().map(IssueMapper::toResponse).toList();
    }

    /**
     * Caller đã tìm issues.issue_id và kiểm EDIT_ISSUE; khóa projects.project_id của issue trước mọi ghi.
     * Refresh sau khóa để status/version không còn là bản đọc cũ trong lúc chờ reorder hoặc sprint mutation.
     * Chỉ khóa/đọc; caller giữ transaction đến cuối và tự ghi trường cần đổi, không retry hay đổi project.
     */
    private void lockAndRefresh(Issue issue) {
        projectRepository.findByIdForUpdate(issue.getProject().getProjectId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy dự án!"));
        entityManager.refresh(issue);
    }

    /** Caller đã kiểm quyền và giữ transaction/khóa project; lưu, flush rồi map version mới, lỗi rollback cả luồng. */
    private IssueResponse saveResponse(Issue issue) {
        Issue saved = issueRepository.save(issue); entityManager.flush(); return IssueMapper.toResponse(saved);
    }
}
