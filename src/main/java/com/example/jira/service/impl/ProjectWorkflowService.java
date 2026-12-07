package com.example.jira.service.impl;
import com.example.jira.entity.*;
import com.example.jira.dto.workflow.*;
import com.example.jira.dto.issue.issue_status.IssueStatusResponse;
import com.example.jira.repository.*;
import com.example.jira.mapper.IssueStatusMapper;
import com.example.jira.security.ProjectSecurity;
import com.example.jira.enums.*;
import com.example.jira.exception.*;
import com.example.jira.service.AuditLogService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.List;

@Service @RequiredArgsConstructor
public class ProjectWorkflowService {
    private final ProjectRepository projects;
    private final ProjectWorkflowRuleRepository rules;
    private final IssueStatusRepository statuses;
    private final ProjectSecurity security;
    private final EntityManager em;
    private final AuditLogService audit;

    /** projectId từ URL thuộc projects; kiểm VIEW_PROJECT trước đọc các cạnh, không lấy mẫu thay tập rỗng. */
    @Transactional(readOnly=true)
    public List<ProjectWorkflowRuleResponse> list(int projectId) {
        readProject(projectId);
        return rules.findByProject_ProjectIdOrderByRuleId(projectId).stream().map(this::response).toList();
    }

    /** Nguồn là status ID trong issue_statuses, project lấy từ URL. Chỉ đọc cạnh của project đã được VIEW_PROJECT. */
    @Transactional(readOnly=true)
    public List<IssueStatusResponse> allowed(int projectId,int from) {
        readProject(projectId);
        if(from<=0)throw badInput();
        if(!statuses.existsById(from))throw new NotFoundException("Không tìm thấy trạng thái nguồn");
        return rules.findByProject_ProjectIdAndFromStatus_StatusIdOrderByRuleId(projectId,from).stream()
                .map(r->IssueStatusMapper.toResponse(r.getToStatus())).toList();
    }

    /** Hai status ID do PM chọn; khóa project rồi kiểm lại quyền trước lưu cạnh và audit trong cùng transaction. */
    @Transactional
    public ProjectWorkflowRuleResponse create(int projectId,WorkflowRuleRequest request) {
        Project project=lockProject(projectId);
        // Không cho cạnh tự quay lại hoặc ID âm; trạng thái không thuộc project, chỉ cạnh mới có phạm vi project.
        if(request==null||request.getFromStatusId()<=0||request.getToStatusId()<=0||request.getFromStatusId()==request.getToStatusId())throw badInput();
        int from=request.getFromStatusId(),to=request.getToStatusId();
        if(rules.existsByProject_ProjectIdAndFromStatus_StatusIdAndToStatus_StatusId(projectId,from,to))throw new ConflictException("Quy tắc đã tồn tại trong dự án");
        var source=statuses.findById(from).orElseThrow(()->new NotFoundException("Không tìm thấy trạng thái nguồn"));
        var target=statuses.findById(to).orElseThrow(()->new NotFoundException("Không tìm thấy trạng thái đích"));
        var rule=new ProjectWorkflowRule();rule.setProject(project);rule.setFromStatus(source);rule.setToStatus(target);
        rules.saveAndFlush(rule);
        audit.logProjectAction("ADD_WORKFLOW_RULE",EntityType.PROJECT,projectId,projectId,"Thêm rule ID "+rule.getRuleId()+": status ID "+from+" → "+to);
        return response(rule);
    }

    /** ruleId thuộc project_workflow_rules; tìm cả project/rule, không xóa cạnh của project khác hoặc lịch sử issue. */
    @Transactional
    public void delete(int projectId,int ruleId) {
        lockProject(projectId);
        if(ruleId<=0)throw badInput();
        var rule=rules.findByRuleIdAndProject_ProjectId(ruleId,projectId).orElseThrow(()->new NotFoundException("Không tìm thấy quy tắc của dự án"));
        int from=rule.getFromStatus().getStatusId(),to=rule.getToStatus().getStatusId();
        rules.delete(rule);rules.flush();
        audit.logProjectAction("DELETE_WORKFLOW_RULE",EntityType.PROJECT,projectId,projectId,"Xóa rule ID "+ruleId+": status ID "+from+" → "+to);
    }

    /** Khóa cùng hàng projects với đổi status/kéo board; membership được refresh sau chờ để quyền cũ không ghi tiếp. */
    private Project lockProject(int projectId) {
        if(projectId<=0)throw badInput();
        security.requirePermission(projectId,PermissionName.MANAGE_WORKFLOW);
        var project=projects.findByIdForUpdate(projectId).orElseThrow(()->new NotFoundException("Không tìm thấy dự án"));
        security.requirePermissionAfterProjectLock(project,PermissionName.MANAGE_WORKFLOW,em);
        return project;
    }

    /** Thiếu quyền dừng trước truy vấn cạnh; project không tồn tại chỉ trả404 sau kiểm quyền. Không ghi DB. */
    private void readProject(int projectId) {
        if(projectId<=0)throw badInput();
        security.requirePermission(projectId,PermissionName.VIEW_PROJECT);
        if(!projects.existsById(projectId))throw new NotFoundException("Không tìm thấy dự án");
    }
    /** Map trong transaction để lấy tên/nhóm và project ID mà không trả entity lazy ra controller. */
    private ProjectWorkflowRuleResponse response(ProjectWorkflowRule rule) {
        return new ProjectWorkflowRuleResponse(rule.getRuleId(),rule.getProject().getProjectId(),IssueStatusMapper.toResponse(rule.getFromStatus()),IssueStatusMapper.toResponse(rule.getToStatus()));
    }
    /** Body hoặc ID sai dừng trước ghi; không coi dữ liệu sai là cạnh trùng. */
    private ResponseStatusException badInput(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Chọn dự án và hai trạng thái khác nhau, hợp lệ");}
}
