package com.example.jira.regression;

import com.example.jira.config.DatabaseSeeder;
import com.example.jira.entity.*;
import com.example.jira.enums.*;
import com.example.jira.repository.*;
import com.example.jira.security.ProjectSecurity;
import com.example.jira.security.jwt.JwtUtil;
import com.example.jira.dto.issue.CreateIssueRequest;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.util.AopTestUtils;
import org.springframework.aop.framework.ProxyFactory;
import org.aopalliance.intercept.MethodInterceptor;
import com.example.jira.service.NotificationService;
import com.example.jira.service.impl.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Chạy trên container hoặc cluster PostgreSQL riêng do script tạo; không dùng DB jira của ứng dụng. */
@DataJpaTest(properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.show-sql=false",
        "app.jwt.secret=" + SecurityRegressionTest.SECRET, "app.jwt.expiration=60000"}, showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = PostgresRegressionIT.Config.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PostgresRegressionIT {
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("jira_regression").withUsername("regression").withPassword("test-only");
    static boolean containerStarted;
    // Local mode do script tạo cluster mới. Kiểm đích trước Spring/Hibernate DDL, không fallback DB ứng dụng.
    static void verifyLocalDatabase(String url, String user, String password, String directory) {
        if (!"jdbc:postgresql://127.0.0.1:55432/jira_regression".equals(url) || !"regression".equals(user)
                || directory == null || !java.nio.file.Path.of(directory).toAbsolutePath().normalize().getParent()
                    .getFileName().toString().matches("test-postgres-[a-f0-9]{32}")) {
            throw new IllegalStateException("Refusing unsafe local test datasource");
        }
        try (var connection = java.sql.DriverManager.getConnection(url, user, password);
             var statement = connection.createStatement();
             var rs = statement.executeQuery("select current_database(), current_user, current_setting('data_directory')")) {
            if (!rs.next() || !"jira_regression".equals(rs.getString(1)) || !"regression".equals(rs.getString(2))
                    || !java.nio.file.Path.of(rs.getString(3)).toRealPath().equals(java.nio.file.Path.of(directory).toRealPath())) {
                throw new IllegalStateException("Refusing database not owned by local test script");
            }
        } catch (Exception e) { throw new IllegalStateException("Local PostgreSQL pre-DDL verification failed", e); }
    }
    // Cấp thông tin kết nối từ container đang chạy, ghi đè datasource mặc định của ứng dụng.
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        String local = System.getProperty("test.pg.url");
        if (local != null) {
            String user = System.getProperty("test.pg.user"); String password = System.getProperty("test.pg.password", "");
            verifyLocalDatabase(local, user, password, System.getProperty("test.pg.data"));
            r.add("spring.datasource.url", () -> local); r.add("spring.datasource.username", () -> user);
            r.add("spring.datasource.password", () -> password); return;
        }
        POSTGRES.start(); containerStarted = true;
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl); r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
    }
    @org.springframework.boot.test.context.TestConfiguration @EntityScan("com.example.jira.entity")
    @EnableJpaRepositories("com.example.jira.repository")
    @Import({BoardServiceImpl.class, SprintServiceImpl.class, IssueServiceImpl.class, RefreshTokenServiceImpl.class,
            AuthServiceImpl.class, BacklogService.class, BoardCardService.class, BoardWipPolicy.class,
            IssueQueryService.class, AuditLogServiceImpl.class, ContainerManagementService.class,
            SprintMetricsService.class, ScrumReportService.class, AccountManagementService.class,
            ProjectMemberServiceImpl.class, UserRoleServiceImpl.class, com.example.jira.security.GlobalSecurity.class,
            com.example.jira.security.CustomUserDetailsService.class, IssueCommentServiceImpl.class,
            NotificationInboxService.class, AdminQueryService.class, ProjectAuditQueryService.class, DatabaseSeeder.class, IssueAttachmentServiceImpl.class,ProjectIssueTypeServiceImpl.class,WorkflowRuleServiceImpl.class,ProjectWorkflowService.class,IssueStatusServiceImpl.class,IssueTypeServiceImpl.class,AdminUserQueryService.class,com.example.jira.security.AdminRoleLock.class,AdminRoleQueryService.class,PermissionServiceImpl.class,RolePermissionServiceImpl.class,ProjectServiceImpl.class,ProjectStatsRepository.class})
    static class Config {
        // Cleanup container chạy khi context đóng; local cluster do script dừng sau khi Maven kết thúc.
        @Bean org.springframework.beans.factory.DisposableBean postgresCleanup() {
            return () -> { if (containerStarted) { POSTGRES.stop(); containerStarted = false; } };
        }
        @Bean com.example.jira.mapper.ProjectMapper projectMapper(){return new com.example.jira.mapper.ProjectMapper();}
        @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(4); }
        // Authentication thật trong integration account để kiểm mật khẩu/disabled qua DaoAuthenticationProvider.
        @Bean AuthenticationManager authenticationManager(com.example.jira.security.CustomUserDetailsService details,PasswordEncoder encoder) {
            var provider = new org.springframework.security.authentication.dao.DaoAuthenticationProvider();
            provider.setUserDetailsService(details); provider.setPasswordEncoder(encoder);
            return new org.springframework.security.authentication.ProviderManager(provider);
        }
        @Bean JwtUtil jwt() {
            return new JwtUtil();
        }
    }
    @MockBean ProjectSecurity security;
    @MockBean NotificationService notifications;
    @Autowired IssueAttachmentContentRepository attachmentContentRows;
    @Autowired IssueAttachmentServiceImpl attachmentService;
    @Autowired IssueAttachmentRepository attachmentRows;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;
    @Autowired EntityManager em;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired IssueRepository issues;
    @Autowired IssueStatusRepository statuses;
    @Autowired BoardRepository boards;
    @Autowired BoardColumnRepository columns;
    @Autowired SprintRepository sprints;
    @Autowired SprintIssueRepository backlog;
    @Autowired RefreshTokenRepository tokens;
    @Autowired IssueTypeRepository types;
    @Autowired ProjectIssueTypeRepository projectTypes;
    @Autowired WorkflowRuleRepository workflow;
    @Autowired ProjectWorkflowRuleRepository projectWorkflow;
    @Autowired ProjectWorkflowService projectWorkflowService;
    @Autowired BoardServiceImpl boardService;
    @Autowired SprintServiceImpl sprintService;
    @Autowired IssueServiceImpl issueService;
    @Autowired RefreshTokenServiceImpl refreshService;
    @Autowired AuthServiceImpl authService;
    @Autowired BacklogService backlogService;
    @Autowired BoardCardService boardCardService;
    @Autowired BoardIssueRepository boardRanks;
    @Autowired BoardColumnStatusRepository boardMappings;
    @Autowired IssueQueryService issueQueryService;
    @Autowired AuditLogServiceImpl auditService;
    @Autowired ContainerManagementService containers;
    @Autowired SprintMetricsService metricService;
    @Autowired ScrumReportService reports;
    @Autowired SprintMetricRepository metricRows;
    @Autowired SprintMetricPointRepository metricPoints;
    @Autowired AccountManagementService accounts;
    @Autowired ProjectMemberServiceImpl memberService;
    @Autowired UserRoleServiceImpl roleService;
    @Autowired UserRoleRepository roleRows;
    @Autowired UserRoleAssignmentRepository roleAssignments;
    @Autowired ProjectMemberRepository members;
    @Autowired RolePermissionRepository permissionLinks;
    @Autowired PasswordEncoder encoder;
    @Autowired JwtUtil jwt;
    @Autowired IssueCommentServiceImpl commentService;
    @Autowired IssueCommentRepository commentRows;
    @Autowired NotificationInboxService inbox;
    @Autowired NotificationRepository notificationRows;
    @Autowired AdminQueryService adminQueries;
    @Autowired ProjectAuditQueryService projectAudit;
    @Autowired DatabaseSeeder seeder;
    @Autowired ProjectIssueTypeServiceImpl configurationTypes;
    @Autowired WorkflowRuleServiceImpl configurationWorkflow;
    @Autowired IssueStatusServiceImpl configurationStatus;
    @Autowired IssueTypeServiceImpl configurationCatalog;
    @Autowired AdminUserQueryService adminDirectory;
    User caller;
    Project project;

    // Làm sạch chỉ DB container riêng trước mỗi case; ghi fixture đã commit để hai thread cùng thấy.
    @BeforeEach void seedIsolatedDatabase() {
        assertThat(jdbc.queryForObject("select current_database()", String.class)).isEqualTo("jira_regression");
        jdbc.execute("TRUNCATE users, projects, issue_types, issue_statuses, user_roles, permissions, workflow_rules RESTART IDENTITY CASCADE");
        caller = Fixtures.user(0); caller.setUserName("caller"); caller.setEmail("caller@test.invalid"); caller = users.saveAndFlush(caller);
        Fixtures.login(caller.getUserId()); project = Fixtures.project(0); project.setLead(caller); project = projects.saveAndFlush(project);
    }
    @AfterEach void clearIdentity() { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }

    // Khóa duy nhất email phải do PostgreSQL bảo vệ, kể cả khi bỏ qua check exists ở service.
    @Test void duplicateEmailViolatesDatabaseConstraint() {
        var duplicate = Fixtures.user(0); duplicate.setEmail(caller.getEmail());
        assertThatThrownBy(() -> users.saveAndFlush(duplicate)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(users.count()).isEqualTo(1);
    }
    // Migration được chạy lặp trên DB test và vẫn giữ ràng buộc chống trùng, không sửa dữ liệu cũ.
    @Test void uniquenessMigrationIsRepeatableAndRejectsDuplicateNumbers() throws Exception {
        String sql = java.nio.file.Files.readString(java.nio.file.Path.of("scripts/migrations/001_issue_uniqueness.sql"));
        jdbc.execute(sql); jdbc.execute(sql);
        var original = persistedIssue();
        var duplicate = new Issue(); duplicate.setSummary("Duplicate number"); duplicate.setProject(project);
        duplicate.setIssueType(original.getIssueType()); duplicate.setStatus(original.getStatus());
        duplicate.setIssueNumber(original.getIssueNumber()); duplicate.setIssueKey("OTHER-KEY");
        assertThatThrownBy(() -> issues.saveAndFlush(duplicate))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(issues.count()).isEqualTo(1);
    }
    // JPQL MAX phải lọc project, không lấy issue number của project khác.
    @Test void maxIssueNumberIsScopedByProject() {
        var i = persistedIssue(); i.setIssueNumber(7); issues.saveAndFlush(i);
        assertThat(issues.findMaxIssueNumberByProjectId(project.getProjectId())).contains(7);
        assertThat(issues.findMaxIssueNumberByProjectId(999)).isEmpty();
    }
    // Validation toàn tập phải giữ nguyên vị trí cột đầu khi phần tử cuối thuộc board khác.
    @Test void columnReorderingRollsBackWhenLaterColumnIsInvalid() {
        var b1 = persistedBoard("one"); var b2 = persistedBoard("two");
        var c1 = persistedColumn(b1, "Todo", 1); var existing = persistedColumn(b1, "Done", 2);
        var c2 = persistedColumn(b2, "Other", 2);
        when(security.hasPermission(project.getProjectId(), PermissionName.MANAGE_BOARD)).thenReturn(true);
        var a = new com.example.jira.dto.board.UpdateColumnOrderRequest(c1.getColumnId(), 0);
        var b = new com.example.jira.dto.board.UpdateColumnOrderRequest(c2.getColumnId(), 1);
        var token = com.example.jira.dto.board.ColumnOrderToken.of(b1.getBoardId(), List.of(c1, existing));
        assertThatThrownBy(() -> boardService.updateColumnOrder(b1.getBoardId(), token, List.of(a, b))).hasMessageContaining("toàn bộ cột");
        assertThat(columns.findById(c1.getColumnId()).orElseThrow().getPosition()).isEqualTo(1);
    }
    // Đóng sprint với đích không tồn tại phải rollback trạng thái CLOSED đã gán trước đó.
    @Test void invalidDestinationRollsBackSprintCompletion() {
        var s = new Sprint(); s.setProject(project); s.setState(SprintState.ACTIVE); s = sprints.saveAndFlush(s);
        when(security.hasPermission(project.getProjectId(), PermissionName.MANAGE_SPRINT)).thenReturn(true);
        int id = s.getSprintId();
        assertThatThrownBy(() -> sprintService.completeSprint(id, 999)).hasMessageContaining("đích");
        assertThat(sprints.findById(id).orElseThrow().getState()).isEqualTo(SprintState.ACTIVE);
    }
    // Cùng cặp sprint/issue lưu hai lần không tạo hai hàng do khóa chính ghép.
    @Test void duplicateBacklogLinkDoesNotCreateDuplicateRows() {
        var i = persistedIssue(); var s = new Sprint(); s.setProject(project); s.setState(SprintState.FUTURE); s = sprints.saveAndFlush(s);
        when(security.hasPermission(project.getProjectId(), PermissionName.MANAGE_SPRINT)).thenReturn(true);
        sprintService.addIssueToSprint(s.getSprintId(), i.getIssueId()); sprintService.addIssueToSprint(s.getSprintId(), i.getIssueId());
        assertThat(backlog.findBySprint_SprintId(s.getSprintId())).hasSize(1);
    }
    // Seeder chạy lại phải giữ số role, permission, assignment và admin không đổi.
    @Test void seederIsIdempotent() {
        seeder.run(); long usersBefore = users.count();
        var before = jdbc.queryForList("select role_id, permission_id from role_permissions order by role_id, permission_id");
        var permissionsBefore = jdbc.queryForList("select permission_id, permission_name from permissions order by permission_id");
        var assignmentsBefore = jdbc.queryForList("select user_id, role_id from user_role_assignments order by user_id, role_id");
        seeder.run(); assertThat(users.count()).isEqualTo(usersBefore);
        assertThat(jdbc.queryForList("select role_id, permission_id from role_permissions order by role_id, permission_id")).isEqualTo(before);
        assertThat(jdbc.queryForList("select permission_id, permission_name from permissions order by permission_id")).isEqualTo(permissionsBefore);
        assertThat(jdbc.queryForList("select user_id, role_id from user_role_assignments order by user_id, role_id")).isEqualTo(assignmentsBefore);
        assertThat(jdbc.queryForObject("select count(*) from user_roles", Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("select count(*) from users u join user_role_assignments a on a.user_id=u.user_id join user_roles r on r.role_id=a.role_id where u.email='admin@jira.com' and r.role_name='SYSTEM_ADMIN'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from user_roles r join role_permissions rp on r.role_id=rp.role_id join permissions p on p.permission_id=rp.permission_id where r.role_name='SYSTEM_ADMIN' and p.permission_name='CREATE_PROJECT'", Integer.class)).isEqualTo(1);
    }
    // Hai transaction cùng đọc một version: chỉ một cập nhật được commit.
    @Test void optimisticLockRejectsOneConcurrentWriter() throws Exception {
        int id = persistedIssue().getIssueId(); var barrier = new CyclicBarrier(2);
        var outcomes = race(() -> {
            try {
                tx(() -> { var i = issues.findById(id).orElseThrow(); await(barrier); i.setSummary(Thread.currentThread().getName()); em.flush(); return null; });
                return "saved";
            } catch (org.springframework.dao.OptimisticLockingFailureException | jakarta.persistence.OptimisticLockException ex) { return "conflict"; }
        });
        assertThat(outcomes).containsExactlyInAnyOrder("saved", "conflict");
    }
    // BUG-011: verify và rotate đồng thời chỉ nên có một token con còn hiệu lực.
    @Test void concurrentRefreshMustNotForkActiveTokens() throws Exception {
        var old = refreshService.createRefreshToken(caller); var barrier = new CyclicBarrier(2);
        // Gọi đúng caller production, không bọc verify/rotate trong transaction khác hành vi thật.
        var outcomes = withPausedReads(refreshService, "refreshTokenRepository", tokens, RefreshTokenRepository.class,
                "findByTokenValueForUpdate", () -> race(() -> { await(barrier); return outcome(() -> authService.refreshToken(old.getTokenValue())); }));
        assertThat(outcomes.stream().filter(o -> o.failure() == null).count()).isEqualTo(1);
        for (var result : outcomes) {
            if (result.failure() != null) assertThat(result.failure()).hasMessageContaining("reuse detected");
        }
        assertThat(tokens.findByFamilyId(old.getFamilyId()).stream().filter(t -> !t.isRevoked()).count()).isLessThanOrEqualTo(1);
    }
    // Tạo trực tiếp trong ACTIVE phải lưu người nhận, liên kết, audit và scope cùng transaction.
    @Test void createAssignedIssueInsideSprintCommitsTogether() {
        var recipient=createRecipient();var sprint=persistedSprint(SprintState.ACTIVE);tx(()->{metricService.start(sprint);return true;});
        var request=createOptions(recipient.getUserId(),sprint.getSprintId());var result=issueService.createIssue(request);
        assertThat(issues.findById(result.getIssueId()).orElseThrow().getAssignee().getUserId()).isEqualTo(recipient.getUserId());
        assertThat(backlog.existsById(new SprintIssueId(sprint.getSprintId(),result.getIssueId()))).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where project_id=? and action in ('CREATE_ISSUE','ASSIGN_ISSUE','ADD_SPRINT_ISSUE')",Integer.class,project.getProjectId())).isEqualTo(3);
        assertThat(reports.summary(sprint.getSprintId()).current().issueCount()).isEqualTo(1);
    }
    // Notification lỗi sau flush issue phải khôi phục cả counter; không để lại công việc tạo dở.
    @Test void createNotificationFailureRollsBackIssueAndSequence() {
        var recipient=createRecipient();var request=createOptions(recipient.getUserId(),null);
        doThrow(new IllegalStateException("notification failure")).when(notifications).sendNotification(anyInt(),any(),any(),any(),anyString());
        assertThatThrownBy(()->issueService.createIssue(request)).hasMessageContaining("notification failure");
        assertThat(issues.count()).isZero();assertThat(jdbc.queryForObject("select issue_sequence from projects where project_id=?",Integer.class,project.getProjectId())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs",Integer.class)).isZero();
    }
    // Lỗi lúc thêm sprint xảy ra sau tạo issue/audit nhưng rollback phải xóa mọi bản ghi mới.
    @Test void createSprintLinkFailureRollsBackIssueAuditAndMetrics() {
        var recipient=createRecipient();var sprint=persistedSprint(SprintState.FUTURE);var request=createOptions(recipient.getUserId(),sprint.getSprintId());
        jdbc.execute("create function regression_reject_create_link() returns trigger language plpgsql as $$ begin raise exception 'create link failure'; end $$");
        jdbc.execute("create trigger regression_reject_create_link before insert on sprint_issues for each row execute function regression_reject_create_link()");
        try {
            assertThatThrownBy(()->issueService.createIssue(request)).hasStackTraceContaining("create link failure");
            assertThat(issues.count()).isZero();assertThat(backlog.count()).isZero();
            assertThat(jdbc.queryForObject("select count(*) from audit_logs",Integer.class)).isZero();
            assertThat(jdbc.queryForObject("select issue_sequence from projects where project_id=?",Integer.class,project.getProjectId())).isZero();
        }finally{jdbc.execute("drop trigger regression_reject_create_link on sprint_issues");jdbc.execute("drop function regression_reject_create_link()");}
    }
    /** Fixture chỉ trong DB test đã xác minh: người nhận là thành viên đúng project. */
    private User createRecipient(){
        var recipient=Fixtures.user(0);recipient.setEmail("recipient@test.invalid");recipient.setUserName("recipient");recipient=users.saveAndFlush(recipient);
        var role=roleRows.saveAndFlush(Fixtures.role(0,"CREATE_RECIPIENT"));var member=new ProjectMember();member.setId(new ProjectMemberId(project.getProjectId(),recipient.getUserId()));member.setProject(project);member.setUser(recipient);member.setRole(role);members.saveAndFlush(member);return recipient;
    }
    /** Tạo dữ liệu đầu vào chuẩn, không gán type vào project; quyền được mock riêng trong DataJpaTest này. */
    private CreateIssueRequest createOptions(Integer assignee,Integer sprint){
        var type=new IssueType();type.setTypeName("Task");type=types.saveAndFlush(type);statuses.saveAndFlush(Fixtures.status(0,"To do",StatusCategory.TO_DO));
        when(security.hasPermission(project.getProjectId(),PermissionName.CREATE_ISSUE)).thenReturn(true);when(security.hasPermission(project.getProjectId(),PermissionName.MANAGE_SPRINT)).thenReturn(true);
        when(security.hasPermission(project.getProjectId(),PermissionName.VIEW_PROJECT)).thenReturn(true); var r=new CreateIssueRequest();r.setProjectId(project.getProjectId());r.setIssueTypeId(type.getIssueTypeId());r.setSummary("Atomic create");r.setPriority("MEDIUM");r.setAssigneeId(assignee);r.setSprintId(sprint);return r;
    }

    // BUG-012: hai request tạo issue thật cùng lúc phải thành công và sinh hai mã khác nhau.
    @Test void concurrentIssueCreationMustReturnDistinctKeys() throws Exception {
        var barrier = new CyclicBarrier(2);
        var type = new IssueType(); type.setTypeName("Task"); type = types.saveAndFlush(type);
        projectTypes.saveAndFlush(new ProjectIssueType(new ProjectIssueTypeId(project.getProjectId(), type.getIssueTypeId()), project, type, true));
        statuses.saveAndFlush(Fixtures.status(0, "To Do", StatusCategory.TO_DO));
        int typeId = type.getIssueTypeId(); int projectId = project.getProjectId(); int userId = caller.getUserId();
        when(security.hasPermission(projectId, PermissionName.CREATE_ISSUE)).thenReturn(true);
        var outcomes = withPausedReads(issueService, "issueRepository", issues, IssueRepository.class,
                "findMaxIssueNumberByProjectId", () -> race(() -> {
            Fixtures.login(userId);
            try {
                var r = new CreateIssueRequest(); r.setProjectId(projectId); r.setIssueTypeId(typeId); r.setSummary("Parallel task");
                await(barrier); return outcome(() -> issueService.createIssue(r));
            } finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
        }));
        assertThat(outcomes).allSatisfy(o -> assertThat(o.failure()).isNull());
        assertThat(issues.findByProject_ProjectId(projectId)).hasSize(2);
        assertThat(jdbc.queryForObject("select count(*) from (select issue_key from issues group by issue_key having count(*) > 1) duplicates", Integer.class)).isZero();
    }
    // BUG-013: notification lỗi không được để status và lịch sử commit từng phần.
    @Test void failedNotificationMustNotLeavePartialStatusChange() {
        var issue = persistedIssue();
        var other = Fixtures.user(0); other.setEmail("assignee@test.invalid"); other = users.saveAndFlush(other);
        var from = statuses.saveAndFlush(Fixtures.status(0, "To Do", StatusCategory.TO_DO));
        var to = statuses.saveAndFlush(Fixtures.status(0, "Doing", StatusCategory.IN_PROGRESS));
        var rule = new ProjectWorkflowRule(); rule.setProject(project); rule.setFromStatus(from); rule.setToStatus(to); projectWorkflow.saveAndFlush(rule);
        issue.setStatus(from); issue.setAssignee(other); issue = issues.saveAndFlush(issue);
        when(security.hasPermission(project.getProjectId(), PermissionName.EDIT_ISSUE)).thenReturn(true);
        doThrow(new IllegalStateException("notification unavailable")).when(notifications)
                .sendNotification(anyInt(), any(), any(), any(), anyString());
        int id = issue.getIssueId(); int toId = to.getStatusId();
        assertThatThrownBy(() -> issueService.changeIssueStatus(id, toId)).hasMessageContaining("notification unavailable");
        assertThat(jdbc.queryForObject("select status_id from issues where issue_id=?", Integer.class, id)).isEqualTo(from.getStatusId());
        assertThat(jdbc.queryForObject("select count(*) from issue_transitions where issue_id=?", Integer.class, id)).isZero();
    }
    // JPQL phải giữ status null, loại DONE theo category và chỉ loại link FUTURE/ACTIVE, không loại lịch sử CLOSED.
    @Test void productBacklogFiltersActualDatabaseScopeAndKeepsNullRelations() throws Exception {
        var sql = java.nio.file.Files.readString(java.nio.file.Path.of("scripts/migrations/002_backlog_order.sql"));
        jdbc.execute(sql); jdbc.execute(sql);
        var plain = persistedIssue();
        var completed = additionalIssue(2); completed.setStatus(statuses.saveAndFlush(Fixtures.status(0,"Completed",StatusCategory.DONE))); issues.saveAndFlush(completed);
        var open = additionalIssue(3); var historical = additionalIssue(4);
        var future = persistedSprint(SprintState.FUTURE); var closed = persistedSprint(SprintState.CLOSED);
        saveLink(future,open); saveLink(closed,historical);
        assertThat(backlogService.product(project.getProjectId())).extracting(com.example.jira.dto.issue.IssueResponse::getIssueId)
                .containsExactly(plain.getIssueId(),historical.getIssueId());
        assertThat(backlogService.sprint(closed.getSprintId())).extracting(com.example.jira.dto.issue.IssueResponse::getIssueId).containsExactly(historical.getIssueId());
    }
    // Rank thật được commit và đọc lại từ transaction khác; request stale không được đổi phần nào của thứ tự.
    @Test void backlogOrdersPersistAndStaleOrderDoesNotWrite() {
        var a = persistedIssue(); var b = additionalIssue(2); var sprint = persistedSprint(SprintState.FUTURE);
        int projectId = project.getProjectId(); when(security.hasPermission(projectId,PermissionName.EDIT_ISSUE)).thenReturn(true);
        backlogService.orderProduct(projectId,List.of(b.getIssueId(),a.getIssueId()));
        assertThat(backlogService.product(projectId)).extracting(com.example.jira.dto.issue.IssueResponse::getIssueId).containsExactly(b.getIssueId(),a.getIssueId());
        assertThatThrownBy(() -> backlogService.orderProduct(projectId,List.of(a.getIssueId())))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThat(issues.findById(b.getIssueId()).orElseThrow().getBacklogPosition()).isZero();
        when(security.hasPermission(projectId,PermissionName.MANAGE_SPRINT)).thenReturn(true);
        sprintService.addIssueToSprint(sprint.getSprintId(),a.getIssueId()); sprintService.addIssueToSprint(sprint.getSprintId(),b.getIssueId());
        backlogService.orderSprint(sprint.getSprintId(),List.of(b.getIssueId(),a.getIssueId()));
        assertThat(backlogService.sprint(sprint.getSprintId())).extracting(com.example.jira.dto.issue.IssueResponse::getIssueId).containsExactly(b.getIssueId(),a.getIssueId());
        sprintService.removeIssueFromSprint(sprint.getSprintId(),b.getIssueId());
        assertThat(issues.findById(b.getIssueId()).orElseThrow().getBacklogPosition()).isNull();
        assertThat(backlogService.product(projectId)).extracting(com.example.jira.dto.issue.IssueResponse::getIssueId).containsExactly(b.getIssueId());
    }
    // Lỗi sau saveAll nhưng trước commit phải rollback tất cả rank đã gán, không chỉ dừng response.
    @Test void failedBacklogWriteRollsBackAllPositions() {
        var a = persistedIssue(); var b = additionalIssue(2); int projectId = project.getProjectId();
        when(security.hasPermission(projectId,PermissionName.EDIT_ISSUE)).thenReturn(true);
        var factory = new ProxyFactory(); factory.setInterfaces(IssueRepository.class); factory.setTarget(issues);
        factory.addAdvice((MethodInterceptor) invocation -> {
            Object result = invocation.proceed();
            if (invocation.getMethod().getName().equals("saveAll")) { em.flush(); throw new IllegalStateException("forced write failure"); }
            return result;
        });
        Object target = AopTestUtils.getUltimateTargetObject(backlogService); ReflectionTestUtils.setField(target,"issues",factory.getProxy());
        try {
            assertThatThrownBy(() -> backlogService.orderProduct(projectId,List.of(b.getIssueId(),a.getIssueId()))).hasMessageContaining("forced write failure");
            assertThat(issues.findById(a.getIssueId()).orElseThrow().getBacklogPosition()).isNull();
            assertThat(issues.findById(b.getIssueId()).orElseThrow().getBacklogPosition()).isNull();
        } finally { ReflectionTestUtils.setField(target,"issues",issues); }
    }
    // Reorder giữ snapshot dưới khóa; cả thêm sprint lẫn chuyển DONE phải chờ trước khi thay scope.
    @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(booleans = {false,true})
    void membershipAndStatusWaitForBacklogReorder(boolean changeStatus) throws Exception {
        var issue = persistedIssue(); var from = statuses.saveAndFlush(Fixtures.status(0,"Todo",StatusCategory.TO_DO));
        var done = statuses.saveAndFlush(Fixtures.status(0,"Completed",StatusCategory.DONE));
        issue.setStatus(from); issue = issues.saveAndFlush(issue);
        var rule = new ProjectWorkflowRule(); rule.setProject(project); rule.setFromStatus(from); rule.setToStatus(done); projectWorkflow.saveAndFlush(rule);
        var sprint = persistedSprint(SprintState.FUTURE); int id = issue.getIssueId(), projectId = project.getProjectId(), callerId = caller.getUserId();
        when(security.hasPermission(eq(projectId),any())).thenReturn(true);
        var snapshot = new CountDownLatch(1); var release = new CountDownLatch(1); var writerAtLock = new CountDownLatch(1);
        var reader = new ProxyFactory(); reader.setInterfaces(IssueRepository.class); reader.setTarget(issues);
        reader.addAdvice((MethodInterceptor) invocation -> {
            Object result = invocation.proceed();
            if (invocation.getMethod().getName().equals("findProductBacklog")) {
                snapshot.countDown(); if (!release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("reorder release timeout");
            }
            return result;
        });
        var writer = new ProxyFactory(); writer.setInterfaces(ProjectRepository.class); writer.setTarget(projects);
        writer.addAdvice((MethodInterceptor) invocation -> {
            if (invocation.getMethod().getName().equals("findByIdForUpdate")) writerAtLock.countDown();
            return invocation.proceed();
        });
        Object readerTarget = AopTestUtils.getUltimateTargetObject(backlogService);
        Object writerTarget = AopTestUtils.getUltimateTargetObject(changeStatus ? issueService : sprintService);
        ReflectionTestUtils.setField(readerTarget,"issues",reader.getProxy()); ReflectionTestUtils.setField(writerTarget,"projectRepository",writer.getProxy());
        var pool = Executors.newFixedThreadPool(2);
        try {
            var reorder = pool.submit(() -> backlogService.orderProduct(projectId,List.of(id)));
            assertThat(snapshot.await(10,TimeUnit.SECONDS)).isTrue();
            var mutation = pool.submit(() -> {
                Fixtures.login(callerId);
                try { if (changeStatus) issueService.changeIssueStatus(id,done.getStatusId()); else sprintService.addIssueToSprint(sprint.getSprintId(),id); }
                finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
            });
            assertThat(writerAtLock.await(10,TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> mutation.get(200,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            release.countDown(); reorder.get(10,TimeUnit.SECONDS); mutation.get(10,TimeUnit.SECONDS);
            assertThat(backlogService.product(projectId)).isEmpty();
        } finally {
            release.countDown(); pool.shutdownNow(); pool.awaitTermination(10,TimeUnit.SECONDS);
            ReflectionTestUtils.setField(readerTarget,"issues",issues); ReflectionTestUtils.setField(writerTarget,"projectRepository",projects);
        }
    }
    // Cùng version chỉ một move được commit; lượt sau đọc version mới dưới khóa và trả 409.
    @Test void concurrentMovesOfSameCardRejectStaleVersion() throws Exception {
        var fixture = moveFixture(0); var issue = fixture.issue();
        var results = race(() -> outcome(() -> authenticatedMove(fixture,issue)));
        assertOneSuccessAndConflict(results);
        assertThat(jdbc.queryForObject("select count(*) from issue_transitions where issue_id=?",Integer.class,issue.getIssueId())).isEqualTo(1);
        assertThat(issues.findById(issue.getIssueId()).orElseThrow().getVersion()).isGreaterThan(issue.getVersion());
        assertThat(boardCardService.cards(fixture.board().getBoardId())).singleElement().satisfies(card -> {
            assertThat(card.columnId()).isEqualTo(fixture.target().getColumnId());
            assertThat(card.version()).isEqualTo(issues.findById(issue.getIssueId()).orElseThrow().getVersion());
        });
    }
    // Hai card khác nhau tranh một chỗ WIP: lượt sau đếm lại dưới khóa, không vượt giới hạn.
    @Test void concurrentCardsCannotOverflowWip() throws Exception {
        var fixture = moveFixture(1); var other = additionalIssue(2); other.setStatus(fixture.issue().getStatus()); other = issues.saveAndFlush(other);
        List<Issue> candidates = List.of(fixture.issue(),other); var index = new java.util.concurrent.atomic.AtomicInteger();
        var results = race(() -> { var card = candidates.get(index.getAndIncrement()); return outcome(() -> authenticatedMove(fixture,card)); });
        assertOneSuccessAndConflict(results);
        assertThat(issues.countInBoardColumn(project.getProjectId(),fixture.target().getColumnId(),0)).isEqualTo(1);
        assertThat(boardRanks.count()).isEqualTo(1);
    }
    // Không thể đi vòng WIP bằng API đổi status; lỗi notification sau kiểm WIP cũng rollback rank/status/history.
    @Test void directStatusAndFailedMovePreserveWipAndAtomicity() {
        var fixture = moveFixture(1); var occupied = additionalIssue(2); occupied.setStatus(fixture.to()); occupied = issues.saveAndFlush(occupied);
        int id = fixture.issue().getIssueId();
        assertThatThrownBy(() -> issueService.changeIssueStatus(id,fixture.to().getStatusId()))
                .isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
        assertThat(boardRanks.count()).isZero();
        occupied.setStatus(fixture.issue().getStatus()); issues.saveAndFlush(occupied);
        var recipient = Fixtures.user(0); recipient.setEmail("board-recipient@test.invalid"); recipient = users.saveAndFlush(recipient);
        var updated = issues.findById(id).orElseThrow(); updated.setAssignee(recipient); updated = issues.saveAndFlush(updated);
        doThrow(new IllegalStateException("notification unavailable")).when(notifications).sendNotification(anyInt(),any(),any(),any(),anyString());
        var request = moveRequest(fixture,updated);
        assertThatThrownBy(() -> boardCardService.move(fixture.board().getBoardId(),id,request)).hasMessageContaining("notification unavailable");
        assertThat(issues.findById(id).orElseThrow().getStatus().getStatusId()).isEqualTo(fixture.issue().getStatus().getStatusId());
        assertThat(boardRanks.count()).isZero(); assertThat(jdbc.queryForObject("select count(*) from issue_transitions",Integer.class)).isZero();
    }
    // Move chỉ đổi vị trí cũng tăng version; token cũ không được dùng để kéo lại lần nữa.
    @Test void sameColumnReorderIncrementsVersionAndMappingIsExclusive() {
        var fixture = moveFixture(0); var issue = fixture.issue(); var body = moveRequest(fixture,issue);
        var initial = boardCardService.move(fixture.board().getBoardId(),issue.getIssueId(),body);
        body.setExpectedVersion(initial.version());
        var reordered = boardCardService.move(fixture.board().getBoardId(),issue.getIssueId(),body);
        assertThat(reordered.version()).isGreaterThan(initial.version());
        assertThatThrownBy(() -> boardCardService.move(fixture.board().getBoardId(),issue.getIssueId(),body))
                .isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
        var other = persistedColumn(fixture.board(),"Other",3);
        assertThatThrownBy(() -> boardService.mapStatusToColumn(other.getColumnId(),fixture.to().getStatusId()))
                .isInstanceOf(com.example.jira.exception.ConflictException.class);
        assertThat(boardMappings.findBoardMappings(fixture.board().getBoardId())).hasSize(1);
    }
    /**
     * Hai transaction tranh cùng khóa project: move đứng trước được commit rồi close/remove chạy tiếp;
     * close/remove đứng trước thì move phải đọc lại sprint/link và trả409, dù version issue chưa đổi.
     * Latch chỉ giữ sau truy vấn khóa thật, không thay kết quả DB hoặc mock việc ghi.
     */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"false,false","false,true","true,false","true,true"})
    void sprintMoveIsSerializedWithClosureAndRemoval(boolean complete,boolean moveFirst) throws Exception {
        var fixture=moveFixture(0); var sprint=persistedSprint(SprintState.ACTIVE); saveLink(sprint,fixture.issue());
        int sprintId=sprint.getSprintId(), issueId=fixture.issue().getIssueId(), actorId=caller.getUserId();
        var locked=new CountDownLatch(1); var release=new CountDownLatch(1); var secondAtLock=new CountDownLatch(1);
        var firstRepo=new ProxyFactory(); firstRepo.setInterfaces(ProjectRepository.class); firstRepo.setTarget(projects);
        firstRepo.addAdvice((MethodInterceptor) invocation -> {
            Object result=invocation.proceed();
            if(invocation.getMethod().getName().equals("findByIdForUpdate")) {
                locked.countDown(); if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("project lock release timeout");
            }
            return result;
        });
        var secondRepo=new ProxyFactory(); secondRepo.setInterfaces(ProjectRepository.class); secondRepo.setTarget(projects);
        secondRepo.addAdvice((MethodInterceptor) invocation -> {
            if(invocation.getMethod().getName().equals("findByIdForUpdate"))secondAtLock.countDown();
            return invocation.proceed();
        });
        Object moveTarget=AopTestUtils.getUltimateTargetObject(boardCardService), sprintTarget=AopTestUtils.getUltimateTargetObject(sprintService);
        ReflectionTestUtils.setField(moveTarget,"projects",moveFirst?firstRepo.getProxy():secondRepo.getProxy());
        ReflectionTestUtils.setField(sprintTarget,"projectRepository",moveFirst?secondRepo.getProxy():firstRepo.getProxy());
        Supplier<Outcome> move=()->{
            Fixtures.login(actorId);
            try{return outcome(()->{var body=moveRequest(fixture,fixture.issue());body.setSprintId(sprintId);return boardCardService.move(fixture.board().getBoardId(),issueId,body);});}
            finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}
        };
        Supplier<Outcome> mutation=()->{
            Fixtures.login(actorId);
            try{return outcome(()->{if(complete)sprintService.completeSprint(sprintId,null);else sprintService.removeIssueFromSprint(sprintId,issueId);return true;});}
            finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}
        };
        var pool=Executors.newFixedThreadPool(2);
        try{
            var first=pool.submit((moveFirst?move:mutation)::get); assertThat(locked.await(10,TimeUnit.SECONDS)).isTrue();
            var second=pool.submit((moveFirst?mutation:move)::get); assertThat(secondAtLock.await(10,TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(()->second.get(200,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            release.countDown(); assertThat(first.get(10,TimeUnit.SECONDS).failure()).isNull(); var last=second.get(10,TimeUnit.SECONDS);
            if(moveFirst)assertThat(last.failure()).isNull();
            else assertThat(last.failure()).isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,e->assertThat(e.getStatusCode().value()).isEqualTo(409));
            assertThat(backlog.existsById(new SprintIssueId(sprintId,issueId))).isFalse();
            assertThat(boardRanks.count()).isEqualTo(moveFirst?1:0);
            assertThat(jdbc.queryForObject("select count(*) from issue_transitions",Integer.class)).isEqualTo(moveFirst?1:0);
        }finally{
            release.countDown();pool.shutdownNow();pool.awaitTermination(10,TimeUnit.SECONDS);
            ReflectionTestUtils.setField(moveTarget,"projects",projects);ReflectionTestUtils.setField(sprintTarget,"projectRepository",projects);
        }
    }

    // Atomic move giữ lịch sử CLOSED, chụp scope mới và audit; commitment lúc start không bị tính lại.
    @Test void atomicSprintMovePreservesHistoryAndMetrics() {
        var item=persistedIssue();item.setStoryPoints(5);item=issues.saveAndFlush(item);
        var history=persistedSprint(SprintState.CLOSED);var active=persistedSprint(SprintState.FUTURE);var target=persistedSprint(SprintState.FUTURE);
        saveLink(history,item);saveLink(active,item);when(security.hasPermission(eq(project.getProjectId()),any())).thenReturn(true);
        sprintService.startSprint(active.getSprintId());
        sprintService.moveIssue(project.getProjectId(),item.getIssueId(),active.getSprintId(),target.getSprintId());
        assertThat(backlog.existsById(new SprintIssueId(history.getSprintId(),item.getIssueId()))).isTrue();
        assertThat(backlog.existsById(new SprintIssueId(active.getSprintId(),item.getIssueId()))).isFalse();
        assertThat(backlog.existsById(new SprintIssueId(target.getSprintId(),item.getIssueId()))).isTrue();
        var metric=metricRows.findBySprint_SprintId(active.getSprintId()).orElseThrow();
        assertThat(metric.getCommittedPoints()).isEqualTo(5);assertThat(metric.getLastTotal()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action='MOVE_SPRINT_ISSUE'",Integer.class)).isEqualTo(1);
        sprintService.moveIssue(project.getProjectId(),item.getIssueId(),target.getSprintId(),null);
        assertThat(backlog.findByIssue_IssueIdAndSprint_StateIn(item.getIssueId(),List.of(SprintState.ACTIVE,SprintState.FUTURE))).isEmpty();
    }
    // Lỗi ở cuối transaction phải phục hồi cả nguồn, đích, rank, audit và điểm báo cáo; không để task rơi về backlog.
    @Test void atomicSprintMoveRollsBackWhenFinalMetricsFails() {
        var item=persistedIssue();var source=persistedSprint(SprintState.ACTIVE);var target=persistedSprint(SprintState.FUTURE);saveLink(source,item);
        when(security.hasPermission(eq(project.getProjectId()),any())).thenReturn(true);
        var broken=mock(SprintMetricsService.class);doThrow(new IllegalStateException("metric write failure")).when(broken).captureActiveProject(project.getProjectId());
        Object service=AopTestUtils.getUltimateTargetObject(sprintService);ReflectionTestUtils.setField(service,"metrics",broken);
        try{assertThatThrownBy(()->sprintService.moveIssue(project.getProjectId(),item.getIssueId(),source.getSprintId(),target.getSprintId())).hasMessageContaining("metric write failure");}
        finally{ReflectionTestUtils.setField(service,"metrics",metricService);}
        assertThat(backlog.existsById(new SprintIssueId(source.getSprintId(),item.getIssueId()))).isTrue();
        assertThat(backlog.existsById(new SprintIssueId(target.getSprintId(),item.getIssueId()))).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action='MOVE_SPRINT_ISSUE'",Integer.class)).isZero();
        assertThat(metricRows.findBySprint_SprintId(source.getSprintId())).isEmpty();
    }
    // Quyền cũ đã nằm trong persistence context; transaction khác thu hồi trước khi move lấy khóa thì phải trả403.
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"role","remove"})
    void atomicMoveRechecksRevokedMembershipWithManagedRole(String operation) {
        var oldRole=roleRows.saveAndFlush(Fixtures.role(0,"SCRUM_MASTER"));
        var deniedRole=roleRows.saveAndFlush(Fixtures.role(0,"DEVELOPER"));
        int permissionId=jdbc.queryForObject("insert into permissions(permission_name) values ('MANAGE_SPRINT') returning permission_id",Integer.class);
        jdbc.update("insert into role_permissions(role_id,permission_id) values (?,?)",oldRole.getRoleId(),permissionId);
        project.setLead(null);project=projects.saveAndFlush(project);
        var membership=new ProjectMember();membership.setId(new ProjectMemberId(project.getProjectId(),caller.getUserId()));membership.setProject(project);membership.setUser(caller);membership.setRole(oldRole);members.saveAndFlush(membership);
        var item=persistedIssue();var source=persistedSprint(SprintState.ACTIVE);var target=persistedSprint(SprintState.FUTURE);saveLink(source,item);
        int projectId=project.getProjectId(),actorId=caller.getUserId(),issueId=item.getIssueId(),sourceId=source.getSprintId(),targetId=target.getSprintId();
        var realSecurity=new ProjectSecurity(members,permissionLinks,projects,new com.example.jira.security.GlobalSecurity(roleAssignments));
        Object service=AopTestUtils.getUltimateTargetObject(sprintService);ReflectionTestUtils.setField(service,"projectSecurity",realSecurity);
        try{new TransactionTemplate(manager).execute(outer->{
            assertThat(realSecurity.hasPermission(projectId,PermissionName.MANAGE_SPRINT)).isTrue();
            var revoke=new TransactionTemplate(manager);revoke.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            revoke.execute(other->{if(operation.equals("role"))jdbc.update("update project_members set role_id=? where project_id=? and user_id=?",deniedRole.getRoleId(),projectId,actorId);
                else jdbc.update("delete from project_members where project_id=? and user_id=?",projectId,actorId);return null;});
            assertThatThrownBy(()->sprintService.moveIssue(projectId,issueId,sourceId,targetId)).satisfies(error->{
                if(error instanceof org.springframework.web.server.ResponseStatusException response)assertThat(response.getStatusCode().value()).isEqualTo(403);
                else assertThat(error).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
            });
            outer.setRollbackOnly();return null;
        });}finally{ReflectionTestUtils.setField(service,"projectSecurity",security);}
        assertThat(backlog.existsById(new SprintIssueId(sourceId,issueId))).isTrue();
        assertThat(backlog.existsById(new SprintIssueId(targetId,issueId))).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action='MOVE_SPRINT_ISSUE'",Integer.class)).isZero();
    }

    // Hai thread chờ khóa project thật: chỉ lượt đầu chuyển được; lượt sau đọc lại nguồn và nhận409.
    @Test void competingAtomicSprintMovesHaveOneWinner() throws Exception {
        var item=persistedIssue();var source=persistedSprint(SprintState.ACTIVE);var a=persistedSprint(SprintState.FUTURE);var b=persistedSprint(SprintState.FUTURE);saveLink(source,item);
        when(security.hasPermission(eq(project.getProjectId()),any())).thenReturn(true);
        int projectId=project.getProjectId(),issueId=item.getIssueId(),actorId=caller.getUserId();
        var locked=new CountDownLatch(1);var release=new CountDownLatch(1);var secondAtLock=new CountDownLatch(1);var count=new java.util.concurrent.atomic.AtomicInteger();
        var proxy=new ProxyFactory();proxy.setInterfaces(ProjectRepository.class);proxy.setTarget(projects);
        proxy.addAdvice((MethodInterceptor) invocation->{
            if(!invocation.getMethod().getName().equals("findByIdForUpdate"))return invocation.proceed();
            int index=count.getAndIncrement();if(index>0)secondAtLock.countDown();Object result=invocation.proceed();
            if(index==0){locked.countDown();if(!release.await(10,TimeUnit.SECONDS))throw new IllegalStateException("move lock release timeout");}return result;
        });
        Object service=AopTestUtils.getUltimateTargetObject(sprintService);ReflectionTestUtils.setField(service,"projectRepository",proxy.getProxy());
        java.util.function.IntFunction<Outcome> move=target->{Fixtures.login(actorId);try{return outcome(()->{sprintService.moveIssue(projectId,issueId,source.getSprintId(),target);return true;});}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}};
        var pool=Executors.newFixedThreadPool(2);
        try{var first=pool.submit(()->move.apply(a.getSprintId()));assertThat(locked.await(10,TimeUnit.SECONDS)).isTrue();
            var second=pool.submit(()->move.apply(b.getSprintId()));assertThat(secondAtLock.await(10,TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(()->second.get(200,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            release.countDown();assertOneSuccessAndConflict(List.of(first.get(10,TimeUnit.SECONDS),second.get(10,TimeUnit.SECONDS)));
            assertThat(backlog.existsById(new SprintIssueId(source.getSprintId(),issueId))).isFalse();
            assertThat(backlog.findByIssue_IssueIdAndSprint_StateIn(issueId,List.of(SprintState.ACTIVE,SprintState.FUTURE))).hasSize(1);
            assertThat(jdbc.queryForObject("select count(*) from audit_logs where action='MOVE_SPRINT_ISSUE'",Integer.class)).isEqualTo(1);
        }finally{release.countDown();pool.shutdownNow();pool.awaitTermination(10,TimeUnit.SECONDS);ReflectionTestUtils.setField(service,"projectRepository",projects);}
    }

    private void assertOneSuccessAndConflict(List<Outcome> results) {
        assertThat(results.stream().filter(result -> result.failure() == null)).hasSize(1);
        assertThat(results.stream().filter(result -> result.failure() != null).toList()).singleElement().satisfies(result ->
                assertThat(result.failure()).isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,e -> assertThat(e.getStatusCode().value()).isEqualTo(409)));
    }
    // Mỗi request chạy ở thread riêng cần danh tính riêng; không kế thừa SecurityContext của thread JUnit.
    private com.example.jira.dto.board.BoardCardResponse authenticatedMove(MoveFixture fixture,Issue issue) {
        Fixtures.login(caller.getUserId());
        try { return boardCardService.move(fixture.board().getBoardId(),issue.getIssueId(),moveRequest(fixture,issue)); }
        finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
    }
    /** Rule của project khác không cho phép kéo thẻ; xóa cạnh đang dùng cũng không để status/rank commit dở. */
    @Test void projectWorkflowDeletionSerializesWithBoardMove() throws Exception {
        var fixture=moveFixture(0);int projectId=project.getProjectId(),issueId=fixture.issue().getIssueId();
        int ruleId=projectWorkflow.findByProject_ProjectIdOrderByRuleId(projectId).get(0).getRuleId();
        var pool=Executors.newSingleThreadExecutor();var pending=new java.util.concurrent.atomic.AtomicReference<java.util.concurrent.Future<?>>();
        try {
            tx(()->{
                projects.findByIdForUpdate(projectId).orElseThrow();
                pending.set(pool.submit(()->assertThatThrownBy(()->authenticatedMove(fixture,fixture.issue())).isInstanceOf(org.springframework.web.server.ResponseStatusException.class)));
                // Lượt move phải chờ khóa project; không được hoàn tất bằng rule vừa đọc trước transaction xóa.
                assertThatThrownBy(()->pending.get().get(150,TimeUnit.MILLISECONDS)).isInstanceOf(java.util.concurrent.TimeoutException.class);
                projectWorkflowService.delete(projectId,ruleId);return null;
            });
            pending.get().get(15,TimeUnit.SECONDS);
            assertThat(issues.findById(issueId).orElseThrow().getStatus().getStatusId()).isEqualTo(fixture.issue().getStatus().getStatusId());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM issue_transitions",Integer.class)).isZero();assertThat(boardRanks.count()).isZero();
        } finally {pool.shutdownNow();}
    }
    private MoveFixture moveFixture(int limit) {
        var issue = persistedIssue(); var from = statuses.saveAndFlush(Fixtures.status(0,"Todo",StatusCategory.TO_DO));
        var to = statuses.saveAndFlush(Fixtures.status(0,"Doing",StatusCategory.IN_PROGRESS)); issue.setStatus(from); issue = issues.saveAndFlush(issue);
        var rule = new ProjectWorkflowRule(); rule.setProject(project); rule.setFromStatus(from); rule.setToStatus(to); projectWorkflow.saveAndFlush(rule);
        var board = persistedBoard("Team"); var column = persistedColumn(board,"Doing",1); column.setWipLimit(limit); column = columns.saveAndFlush(column);
        var mapping = new BoardColumnStatus(); mapping.setId(new BoardColumnStatusId(column.getColumnId(),to.getStatusId())); mapping.setBoardColumn(column); mapping.setIssueStatus(to); boardMappings.saveAndFlush(mapping);
        when(security.hasPermission(eq(project.getProjectId()),any())).thenReturn(true);
        return new MoveFixture(board,column,to,issue);
    }
    private com.example.jira.dto.board.MoveBoardIssueRequest moveRequest(MoveFixture fixture,Issue issue) {
        var body = new com.example.jira.dto.board.MoveBoardIssueRequest(); body.setColumnId(fixture.target().getColumnId()); body.setStatusId(fixture.to().getStatusId());
        body.setPosition(0); body.setExpectedVersion(issue.getVersion()); return body;
    }
    private record MoveFixture(Board board,BoardColumn target,IssueStatus to,Issue issue) { }
    // Count và trang phải cùng scope, optional relation không làm mất issue; %/_ là ký tự thường.
    @Test void issueSearchPaginatesCountsAndEscapesWildcards() {
        var a = persistedIssue(); a.setSummary("Fix_100%"); a = issues.saveAndFlush(a);
        var b = additionalIssue(2); b.setSummary("FixA100x"); issues.saveAndFlush(b); additionalIssue(3);
        var foreign = Fixtures.project(0); foreign.setProjectKey("OTHER"); foreign.setLead(caller); foreign = projects.saveAndFlush(foreign);
        var outsider = new Issue(); outsider.setProject(foreign); outsider.setSummary("Fix_100%"); outsider.setIssueKey("OTHER-1"); outsider.setIssueNumber(1); issues.saveAndFlush(outsider);
        var request = new com.example.jira.dto.issue.IssueSearchRequest(); request.setSize(1); request.setSort("issueNumber"); request.setDirection("ASC"); request.setPage(1);
        var page = issueQueryService.search(project.getProjectId(),request);
        assertThat(page.totalItems()).isEqualTo(3); assertThat(page.totalPages()).isEqualTo(3); assertThat(page.items()).extracting(com.example.jira.dto.issue.IssueResponse::getIssueId).containsExactly(b.getIssueId());
        request.setPage(0); request.setKeyword("_100%");
        var literal = issueQueryService.search(project.getProjectId(),request);
        assertThat(literal.totalItems()).isEqualTo(1); assertThat(literal.items()).extracting(com.example.jira.dto.issue.IssueResponse::getIssueId).containsExactly(a.getIssueId());
    }
    // Tất cả filter AND với project và subquery sprint; status/type/user ID không mở rộng scope.
    @Test void issueSearchCombinesAllFiltersAtDatabase() {
        var a = persistedIssue(); var b = additionalIssue(2);
        var status = statuses.saveAndFlush(Fixtures.status(0,"Todo",StatusCategory.TO_DO)); var type = new IssueType(); type.setTypeName("Task"); type = types.saveAndFlush(type);
        for (var candidate : List.of(a,b)) { candidate.setStatus(status); candidate.setIssueType(type); candidate.setReporter(caller); candidate.setAssignee(caller); candidate.setPriority("HIGH"); issues.saveAndFlush(candidate); }
        var sprint = persistedSprint(SprintState.FUTURE); saveLink(sprint,a);
        var request = new com.example.jira.dto.issue.IssueSearchRequest(); request.setStatusId(status.getStatusId()); request.setTypeId(type.getIssueTypeId());
        request.setAssigneeId(caller.getUserId()); request.setReporterId(caller.getUserId()); request.setPriority("high"); request.setSprintId(sprint.getSprintId());
        assertThat(issueQueryService.search(project.getProjectId(),request).items()).extracting(com.example.jira.dto.issue.IssueResponse::getIssueId).containsExactly(a.getIssueId());
        request.setAssigneeId(null); request.setUnassigned(true);
        assertThat(issueQueryService.search(project.getProjectId(),request).items()).isEmpty();
    }
    // Xóa đủ bảy loại liên kết nhưng giữ issue khác, các định nghĩa và audit ID/key của issue đã xóa.
    @Test void deletingIssueCleansOnlyItsDependenciesAndKeepsAudit() {
        var issue = persistedIssue(); var other = additionalIssue(2); var sprint = persistedSprint(SprintState.FUTURE); saveLink(sprint,issue);
        var board = persistedBoard("Team"); var column = persistedColumn(board,"Todo",0);
        var rank = new BoardIssue(); rank.setId(new BoardIssueId(board.getBoardId(),issue.getIssueId())); rank.setBoard(board); rank.setIssue(issue); rank.setColumn(column); boardRanks.saveAndFlush(rank);
        tx(() -> {
            var comment = new IssueComment(); comment.setIssue(issue); comment.setUser(caller); comment.setCommentText("Delete me"); em.persist(comment);
            var keep = new IssueComment(); keep.setIssue(other); keep.setUser(caller); keep.setCommentText("Keep me"); em.persist(keep);
            var notification = new Notification(); notification.setIssue(issue); notification.setUser(caller); em.persist(notification);
            var transition = new IssueTransition(); transition.setIssue(issue); em.persist(transition);
            var work = new WorkLog(); work.setIssue(issue); work.setUser(caller); work.setTimeSpent(60); em.persist(work);
            var version = new ProjectVersion(); version.setProject(project); version.setVersionName("1"); em.persist(version);
            // MapsId cần reference managed trong transaction fixture, không persist lại issue đã tồn tại.
            var link = new IssueVersion(); link.setId(new IssueVersionId(issue.getIssueId(),version.getVersionId())); link.setIssue(em.getReference(Issue.class,issue.getIssueId())); link.setProjectVersion(version); em.persist(link);
            return null;
        });
        issueQueryService.delete(issue.getIssueId(),issue.getVersion());
        assertThat(issues.findById(issue.getIssueId())).isEmpty(); assertThat(issues.findById(other.getIssueId())).isPresent();
        assertThat(jdbc.queryForObject("select count(*) from issue_comments",Integer.class)).isEqualTo(1);
        for (String table : List.of("notifications","issue_transitions","board_issues","sprint_issues","work_logs","issue_versions")) assertThat(jdbc.queryForObject("select count(*) from " + table,Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from project_versions",Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where entity_type='ISSUE' and project_id=? and entity_id=?",Integer.class,project.getProjectId(),issue.getIssueId())).isEqualTo(1);
    }
    // Audit cũng phải nằm trong transaction xóa: lỗi sau ghi audit khôi phục cả issue và comment.
    @Test void failedDeleteAuditRollsBackIssueAndDependencies() {
        var issue = persistedIssue(); tx(() -> { var comment = new IssueComment(); comment.setIssue(issue); comment.setCommentText("Keep"); em.persist(comment); return null; });
        var factory = new ProxyFactory(); factory.setInterfaces(com.example.jira.service.AuditLogService.class); factory.setTarget(auditService);
        factory.addAdvice((MethodInterceptor) invocation -> { Object result = invocation.proceed(); throw new IllegalStateException("audit failed"); });
        Object target = AopTestUtils.getUltimateTargetObject(issueQueryService); ReflectionTestUtils.setField(target,"audit",factory.getProxy());
        try {
            assertThatThrownBy(() -> issueQueryService.delete(issue.getIssueId(),issue.getVersion())).hasMessageContaining("audit failed");
            assertThat(issues.findById(issue.getIssueId())).isPresent(); assertThat(jdbc.queryForObject("select count(*) from issue_comments",Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from audit_logs where entity_type='ISSUE'",Integer.class)).isZero();
        } finally { ReflectionTestUtils.setField(target,"audit",auditService); }
    }
    // Chặn xóa cây và attachment, không tự dọn dữ liệu từ xa hoặc làm con mất cha.
    @Test void issueDeleteGuardsChildrenAndAttachments() {
        var issue = persistedIssue(); var child = additionalIssue(2); child.setParentIssue(issue); child = issues.saveAndFlush(child);
        assertThatThrownBy(() -> issueQueryService.delete(issue.getIssueId(),issue.getVersion())).hasMessageContaining("issue con");
        issues.delete(child);
        tx(() -> { var attachment = new IssueAttachment(); attachment.setIssue(issue); attachment.setUser(caller); attachment.setFilePath("https://example.invalid/test"); em.persist(attachment); return null; });
        assertThatThrownBy(() -> issueQueryService.delete(issue.getIssueId(),issue.getVersion())).hasMessageContaining("attachment");
        assertThat(issues.findById(issue.getIssueId())).isPresent(); assertThat(jdbc.queryForObject("select count(*) from issue_attachments",Integer.class)).isEqualTo(1);
    }
    // Migration backfill chạy lặp không hạ counter; xóa số cao nhất rồi tạo mới không tái dùng số cũ.
    @Test void issueSequenceSurvivesDeletionAndRepeatMigration() throws Exception {
        var legacy = persistedIssue(); legacy.setIssueNumber(7); legacy.setIssueKey("P0-7"); issues.saveAndFlush(legacy);
        String sql = java.nio.file.Files.readString(java.nio.file.Path.of("scripts/migrations/003_issue_sequence.sql")); jdbc.execute(sql); jdbc.execute(sql);
        var status = statuses.saveAndFlush(Fixtures.status(0,"Todo",StatusCategory.TO_DO));
        var type = new IssueType(); type.setTypeName("Task"); type = types.saveAndFlush(type);
        var link = new ProjectIssueType(); link.setId(new ProjectIssueTypeId(project.getProjectId(),type.getIssueTypeId())); link.setProject(project); link.setIssueType(type); projectTypes.saveAndFlush(link);
        when(security.hasPermission(eq(project.getProjectId()),any())).thenReturn(true);
        var request = new CreateIssueRequest(); request.setProjectId(project.getProjectId()); request.setIssueTypeId(type.getIssueTypeId()); request.setSummary("New");
        var first = issueService.createIssue(request); assertThat(first.getIssueKey()).isEqualTo("P0-8");
        issueQueryService.delete(first.getIssueId(),first.getVersion()); jdbc.execute(sql);
        assertThat(issueService.createIssue(request).getIssueKey()).isEqualTo("P0-9");
    }
    // Xóa nháp trả việc về backlog nhưng giữ liên kết CLOSED; cập nhật ngày/tên trước đó cũng phải commit đúng.
    @Test void deletingFutureSprintReturnsIssuesAndKeepsClosedHistory() {
        var issue = persistedIssue(); issue.setBacklogPosition(7); issues.saveAndFlush(issue);
        var future = persistedSprint(SprintState.FUTURE); var closed = persistedSprint(SprintState.CLOSED); saveLink(future,issue); saveLink(closed,issue);
        var update = new com.example.jira.dto.sprint.UpdateSprintRequest(); update.setSprintName("Draft"); update.setStartDate(java.time.LocalDateTime.of(2026,1,1,0,0)); update.setEndDate(java.time.LocalDateTime.of(2026,1,14,0,0));
        containers.updateSprint(future.getSprintId(),update);
        assertThat(sprints.findById(future.getSprintId()).orElseThrow().getSprintName()).isEqualTo("Draft");
        containers.deleteSprint(future.getSprintId());
        assertThat(sprints.findById(future.getSprintId())).isEmpty(); assertThat(sprints.findById(closed.getSprintId())).isPresent();
        assertThat(backlog.findBySprint_SprintId(closed.getSprintId())).hasSize(1);
        assertThat(issues.findById(issue.getIssueId()).orElseThrow().getBacklogPosition()).isNull();
        assertThat(backlogService.product(project.getProjectId())).extracting(com.example.jira.dto.issue.IssueResponse::getIssueId).containsExactly(issue.getIssueId());
        assertThatThrownBy(() -> containers.deleteSprint(closed.getSprintId())).isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
    }
    // Đúng thứ tự FK và đúng board: xóa board A không xóa card/cấu hình B hoặc issue chung.
    @Test void deletingBoardKeepsOtherBoardAndProjectData() {
        var fixture = moveFixture(0); var other = persistedBoard("Other"); var otherColumn = persistedColumn(other,"Other",0);
        addBoardRank(fixture.board(),fixture.target(),fixture.issue()); addBoardRank(other,otherColumn,fixture.issue());
        var mapping = new BoardColumnStatus(); mapping.setId(new BoardColumnStatusId(otherColumn.getColumnId(),fixture.to().getStatusId())); mapping.setBoardColumn(otherColumn); mapping.setIssueStatus(fixture.to()); boardMappings.saveAndFlush(mapping);
        var update = new com.example.jira.dto.board.UpdateBoardRequest(); update.setBoardName("Renamed"); containers.updateBoard(fixture.board().getBoardId(),update);
        assertThat(boards.findById(fixture.board().getBoardId()).orElseThrow().getBoardName()).isEqualTo("Renamed");
        containers.deleteBoard(fixture.board().getBoardId());
        assertThat(boards.findById(fixture.board().getBoardId())).isEmpty(); assertThat(boards.findById(other.getBoardId())).isPresent();
        assertThat(boardRanks.findBoardRanks(other.getBoardId())).hasSize(1); assertThat(boardMappings.findBoardMappings(other.getBoardId())).hasSize(1);
        assertThat(issues.findById(fixture.issue().getIssueId())).isPresent(); assertThat(statuses.findById(fixture.to().getStatusId())).isPresent();
    }
    // Lỗi sau khi xóa metadata và gọi repository.delete vẫn khôi phục board/rank/mapping/cột.
    @Test void failedBoardDeleteRollsBackAllMetadata() {
        var fixture = moveFixture(0); addBoardRank(fixture.board(),fixture.target(),fixture.issue());
        var factory = new ProxyFactory(); factory.setInterfaces(BoardRepository.class); factory.setTarget(boards);
        factory.addAdvice((MethodInterceptor) invocation -> { Object result = invocation.proceed(); if (invocation.getMethod().getName().equals("delete")) throw new IllegalStateException("delete failed"); return result; });
        Object target = AopTestUtils.getUltimateTargetObject(containers); ReflectionTestUtils.setField(target,"boards",factory.getProxy());
        try {
            assertThatThrownBy(() -> containers.deleteBoard(fixture.board().getBoardId())).hasMessageContaining("delete failed");
            assertThat(boards.findById(fixture.board().getBoardId())).isPresent(); assertThat(columns.findById(fixture.target().getColumnId())).isPresent();
            assertThat(boardRanks.findBoardRanks(fixture.board().getBoardId())).hasSize(1); assertThat(boardMappings.findBoardMappings(fixture.board().getBoardId())).hasSize(1);
        } finally { ReflectionTestUtils.setField(target,"boards",boards); }
    }
    // WIP dựa trên issue thật, không cần có rank; chuyển hết issue rồi mới xóa được cột và rank cũ.
    @Test void columnManagementChecksWipAndRequiresEmptyColumn() {
        var fixture = moveFixture(0); var issue = issues.findById(fixture.issue().getIssueId()).orElseThrow(); issue.setStatus(fixture.to()); issues.saveAndFlush(issue);
        var other = additionalIssue(2); other.setStatus(fixture.to()); issues.saveAndFlush(other);
        var update = new com.example.jira.dto.board.UpdateColumnRequest(); update.setColumnName("Renamed"); update.setWipLimit(1);
        assertThatThrownBy(() -> containers.updateColumn(fixture.target().getColumnId(),update)).isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
        assertThat(columns.findById(fixture.target().getColumnId()).orElseThrow().getColumnName()).isEqualTo("Doing");
        update.setWipLimit(2); containers.updateColumn(fixture.target().getColumnId(),update);
        assertThat(columns.findById(fixture.target().getColumnId()).orElseThrow().getWipLimit()).isEqualTo(2);
        assertThatThrownBy(() -> containers.deleteColumn(fixture.target().getColumnId())).isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
        addBoardRank(fixture.board(),fixture.target(),fixture.issue());
        jdbc.update("update issues set status_id=null where project_id=?",project.getProjectId());
        containers.deleteColumn(fixture.target().getColumnId());
        assertThat(columns.findById(fixture.target().getColumnId())).isEmpty(); assertThat(boardRanks.count()).isZero(); assertThat(boardMappings.count()).isZero(); assertThat(issues.count()).isEqualTo(2);
    }
    private void addBoardRank(Board board,BoardColumn column,Issue issue) {
        var rank = new BoardIssue(); rank.setId(new BoardIssueId(board.getBoardId(),issue.getIssueId())); rank.setBoard(board); rank.setColumn(column); rank.setIssue(issue); boardRanks.saveAndFlush(rank);
    }
    // Snapshot theo các API thật; completed velocity phải giữ nguyên sau sửa và xóa issue CLOSED.
    @Test void scrumSnapshotsTrackScopeEstimatesStatusAndFreezeVelocity() throws Exception {
        String sql = java.nio.file.Files.readString(java.nio.file.Path.of("scripts/migrations/004_scrum_metrics.sql")); jdbc.execute(sql); jdbc.execute(sql);
        var a = persistedIssue(); var b = additionalIssue(2); var from = statuses.saveAndFlush(Fixtures.status(0,"Todo",StatusCategory.TO_DO));
        var done = statuses.saveAndFlush(Fixtures.status(0,"Completed",StatusCategory.DONE));
        a.setStatus(from); a.setStoryPoints(5); a = issues.saveAndFlush(a); b.setStatus(from); b.setStoryPoints(3); b = issues.saveAndFlush(b);
        var rule = new ProjectWorkflowRule(); rule.setProject(project); rule.setFromStatus(from); rule.setToStatus(done); projectWorkflow.saveAndFlush(rule);
        var sprint = persistedSprint(SprintState.FUTURE); saveLink(sprint,a); saveLink(sprint,b);
        int projectId = project.getProjectId(), sprintId = sprint.getSprintId(); when(security.hasPermission(eq(projectId),any())).thenReturn(true);
        sprintService.startSprint(sprintId);
        assertThat(reports.summary(sprintId).committedPoints()).isEqualTo(8); assertThat(reports.burndown(sprintId).baselineAvailable()).isTrue();
        var estimate = new com.example.jira.dto.issue.UpdateIssueRequest(); estimate.setStoryPoints(8); issueService.updateIssue(a.getIssueId(),estimate);
        issueService.changeIssueStatus(b.getIssueId(),done.getStatusId());
        sprintService.removeIssueFromSprint(sprintId,a.getIssueId()); sprintService.addIssueToSprint(sprintId,a.getIssueId());
        sprintService.completeSprint(sprintId,null);
        assertThat(reports.burndown(sprintId).points()).extracting(com.example.jira.dto.report.ScrumReport.Point::remainingPoints).containsExactly(8L,11L,8L,0L,8L,0L);
        var velocity = reports.velocity(projectId,10).get(0); assertThat(velocity.committedPoints()).isEqualTo(8); assertThat(velocity.completedPoints()).isEqualTo(3);
        estimate.setStoryPoints(100); var updated = issueService.updateIssue(b.getIssueId(),estimate);
        assertThat(reports.velocity(projectId,10).get(0).completedPoints()).isEqualTo(3);
        issueQueryService.delete(b.getIssueId(),updated.getVersion());
        assertThat(reports.summary(sprintId).current().totalPoints()).isZero(); assertThat(reports.velocity(projectId,10).get(0).completedPoints()).isEqualTo(3);
        assertThat(metricPoints.count()).isEqualTo(6);
    }
    // Legacy không được trình bày như đã quan sát lúc bắt đầu; CLOSED thiếu snapshot trả null thay vì đoán.
    @Test void legacyScrumReportsExposeMissingHistory() {
        var closed = persistedSprint(SprintState.CLOSED); var active = persistedSprint(SprintState.ACTIVE); var issue = persistedIssue(); saveLink(active,issue);
        when(security.hasPermission(eq(project.getProjectId()),any())).thenReturn(true);
        assertThat(reports.burndown(closed.getSprintId()).points()).isEmpty(); assertThat(reports.summary(closed.getSprintId()).committedPoints()).isNull();
        var update = new com.example.jira.dto.issue.UpdateIssueRequest(); update.setStoryPoints(4); issueService.updateIssue(issue.getIssueId(),update);
        assertThat(metricRows.findBySprint_SprintId(active.getSprintId()).orElseThrow().getOrigin()).isEqualTo("OBSERVED");
        assertThat(reports.burndown(active.getSprintId()).baselineAvailable()).isFalse();
        sprintService.completeSprint(active.getSprintId(),null);
        assertThat(reports.velocity(project.getProjectId(),10)).hasSize(2);
        var legacy = reports.velocity(project.getProjectId(),10).stream().filter(value -> value.sprintId()==closed.getSprintId()).findFirst().orElseThrow();
        assertThat(legacy.completedPoints()).isNull(); assertThat(legacy.completionAvailable()).isFalse();
    }
    // Lỗi ghi point rollback cả ACTIVE/start và CLOSED/finish, không để snapshot dở khác state sprint.
    @Test void metricFailureRollsBackStartAndCompletion() {
        var sprint = persistedSprint(SprintState.FUTURE); when(security.hasPermission(project.getProjectId(),PermissionName.MANAGE_SPRINT)).thenReturn(true);
        var factory = new ProxyFactory(); factory.setInterfaces(SprintMetricPointRepository.class); factory.setTarget(metricPoints);
        factory.addAdvice((MethodInterceptor) invocation -> { Object result=invocation.proceed(); if (invocation.getMethod().getName().equals("save")) throw new IllegalStateException("metric point failed"); return result; });
        Object target = AopTestUtils.getUltimateTargetObject(metricService); ReflectionTestUtils.setField(target,"points",factory.getProxy());
        try {
            assertThatThrownBy(() -> sprintService.startSprint(sprint.getSprintId())).hasMessageContaining("metric point failed");
            assertThat(sprints.findById(sprint.getSprintId()).orElseThrow().getState()).isEqualTo(SprintState.FUTURE);
            assertThat(metricRows.count()).isZero(); assertThat(metricPoints.count()).isZero();
        } finally { ReflectionTestUtils.setField(target,"points",metricPoints); }
        sprintService.startSprint(sprint.getSprintId()); ReflectionTestUtils.setField(target,"points",factory.getProxy());
        try {
            assertThatThrownBy(() -> sprintService.completeSprint(sprint.getSprintId(),null)).hasMessageContaining("metric point failed");
            assertThat(sprints.findById(sprint.getSprintId()).orElseThrow().getState()).isEqualTo(SprintState.ACTIVE);
            assertThat(metricRows.findBySprint_SprintId(sprint.getSprintId()).orElseThrow().getFinishedAt()).isNull(); assertThat(metricPoints.count()).isEqualTo(1);
        } finally { ReflectionTestUtils.setField(target,"points",metricPoints); }
    }
    // Login thật, password hash/stamp/thu hồi phiên và migration lặp; JWT mới mang version DB sau đổi mật khẩu.
    @Test void passwordChangeRevokesSessionsAndLoginUsesNewVersion() throws Exception {
        String sql = java.nio.file.Files.readString(java.nio.file.Path.of("scripts/migrations/005_account_state.sql")); jdbc.execute(sql); jdbc.execute(sql);
        caller.setPasswordHash(encoder.encode("old-password")); caller = users.saveAndFlush(caller);
        var login = new com.example.jira.dto.auth.LoginRequestDTO(); login.setEmail(caller.getEmail()); login.setPassword("old-password");
        var original = authService.login(login); assertThat(jwt.extractVersion(original.getToken())).isZero();
        accounts.profile(new com.example.jira.dto.account.AccountRequests.Profile("renamed","Display"));
        assertThat(users.findById(caller.getUserId()).orElseThrow().getUserName()).isEqualTo("renamed");
        accounts.password(new com.example.jira.dto.account.AccountRequests.Password("old-password","new-password"));
        User changed = users.findById(caller.getUserId()).orElseThrow(); assertThat(changed.getAuthVersion()).isEqualTo(1); assertThat(encoder.matches("new-password",changed.getPasswordHash())).isTrue();
        assertThat(tokens.findAll()).allSatisfy(token -> assertThat(token.isRevoked()).isTrue());
        assertThatThrownBy(() -> authService.login(login)).isInstanceOf(org.springframework.security.authentication.BadCredentialsException.class);
        login.setPassword("new-password"); var next = authService.login(login); assertThat(jwt.extractVersion(next.getToken())).isEqualTo(1);
        assertThatThrownBy(() -> authService.refreshToken(original.getRefreshToken())).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }
    // Hai admin tự gỡ quyền hoặc tự disable cùng lúc chỉ bỏ được một admin; role lock giữ người còn lại.
    @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void concurrentLastAdminMutationsKeepOneEnabledAdmin(boolean disable) throws Exception {
        var second = Fixtures.user(0); second.setEmail("second-admin@test.invalid"); second = users.saveAndFlush(second);
        UserRole admin = makeAdmin(caller); makeAdmin(second); List<Integer> ids=List.of(caller.getUserId(),second.getUserId()); var index=new java.util.concurrent.atomic.AtomicInteger();
        var results=race(() -> {
            int id=ids.get(index.getAndIncrement()); Fixtures.login(id);
            try { return outcome(() -> { if (disable) accounts.enabled(id,false); else accounts.revokeRole(id,admin.getRoleId()); return true; }); }
            finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
        });
        assertOneSuccessAndConflict(results); assertThat(roleAssignments.countEnabledAdmins()).isEqualTo(1);
    }
    // Refresh có thể xong trước mutation, nhưng sau password/disable không được còn refresh con hoạt động.
    @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void refreshCannotEscapePasswordChangeOrDisable(boolean disable) throws Exception {
        User target = caller;
        if (disable) {
            makeAdmin(caller); target=Fixtures.user(0); target.setEmail("session-target@test.invalid"); target=users.saveAndFlush(target);
        }
        target.setPasswordHash(encoder.encode("old-password")); target=users.saveAndFlush(target);
        RefreshToken old=refreshService.createRefreshToken(target); int targetId=target.getUserId(), actorId=caller.getUserId();
        var barrier=new CyclicBarrier(2); var pool=Executors.newFixedThreadPool(2);
        try {
            var mutation=pool.submit(() -> { Fixtures.login(disable?actorId:targetId); await(barrier);
                try { if (disable) accounts.enabled(targetId,false); else accounts.password(new com.example.jira.dto.account.AccountRequests.Password("old-password","new-password")); return true; }
                finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
            });
            var refresh=pool.submit(() -> { await(barrier); return outcome(() -> authService.refreshToken(old.getTokenValue())); });
            assertThat(mutation.get(30,TimeUnit.SECONDS)).isTrue();
            Outcome refreshed=refresh.get(30,TimeUnit.SECONDS);
            if (refreshed.failure()!=null) assertThat(refreshed.failure()).isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,e -> assertThat(e.getStatusCode().value()).isEqualTo(401));
            assertThat(users.findById(targetId).orElseThrow().getAuthVersion()).isEqualTo(1);
            assertThat(tokens.findAll()).allSatisfy(token -> assertThat(token.isRevoked()).isTrue());
            if (disable) assertThat(users.findById(targetId).orElseThrow().isEnabled()).isFalse();
        } finally { pool.shutdownNow(); assertThat(pool.awaitTermination(10,TimeUnit.SECONDS)).isTrue(); }
    }
    // Lỗi audit không được để hash/version mới hoặc refresh đã thu hồi commit riêng.
    @Test void failedPasswordAuditRollsBackCredentialAndSessionChanges() {
        caller.setPasswordHash(encoder.encode("old-password")); caller=users.saveAndFlush(caller); var token=refreshService.createRefreshToken(caller);
        var factory=new ProxyFactory(); factory.setInterfaces(com.example.jira.service.AuditLogService.class); factory.setTarget(auditService);
        factory.addAdvice((MethodInterceptor) invocation -> { invocation.proceed(); throw new IllegalStateException("account audit failed"); });
        Object target=AopTestUtils.getUltimateTargetObject(accounts); ReflectionTestUtils.setField(target,"audit",factory.getProxy());
        try {
            assertThatThrownBy(() -> accounts.password(new com.example.jira.dto.account.AccountRequests.Password("old-password","new-password"))).hasMessageContaining("account audit failed");
            User current=users.findById(caller.getUserId()).orElseThrow(); assertThat(current.getAuthVersion()).isZero(); assertThat(encoder.matches("old-password",current.getPasswordHash())).isTrue();
            assertThat(tokens.findById(token.getTokenId()).orElseThrow().isRevoked()).isFalse();
        } finally { ReflectionTestUtils.setField(target,"audit",auditService); }
    }
    // Đổi role chỉ tác động project_members; hai lượt cấp PM dưới project lock chỉ một lượt thành công.
    @Test void concurrentProjectManagerAssignmentsKeepSingleManager() throws Exception {
        var developer=roleRows.saveAndFlush(Fixtures.role(0,"DEVELOPER")); var manager=roleRows.saveAndFlush(Fixtures.role(0,"PROJECT_MANAGER"));
        var a=Fixtures.user(0); a.setEmail("member-a@test.invalid"); a=users.saveAndFlush(a); var b=Fixtures.user(0); b.setEmail("member-b@test.invalid"); b=users.saveAndFlush(b);
        for (User user : List.of(a,b)) {
            var member=new ProjectMember(); member.setId(new ProjectMemberId(project.getProjectId(),user.getUserId())); member.setProject(project); member.setUser(user); member.setRole(developer); member.setAssignedAt(java.time.LocalDateTime.of(2026,1,1,0,0)); members.saveAndFlush(member);
        }
        int projectId=project.getProjectId(), actorId=caller.getUserId(); List<Integer> ids=List.of(a.getUserId(),b.getUserId()); var index=new java.util.concurrent.atomic.AtomicInteger();
        var results=race(() -> { Fixtures.login(actorId); int id=ids.get(index.getAndIncrement());
            try { return outcome(() -> { memberService.updateRole(projectId,id,manager.getRoleId()); return true; }); }
            finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
        });
        assertThat(results.stream().filter(value -> value.failure()==null)).hasSize(1);
        assertThat(results.stream().filter(value -> value.failure()!=null).toList()).singleElement().satisfies(value -> assertThat(value.failure()).isInstanceOf(com.example.jira.exception.ConflictException.class));
        assertThat(members.countOtherProjectManagers(projectId,-1)).isEqualTo(1); assertThat(roleAssignments.count()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from project_members where assigned_at='2026-01-01 00:00:00'",Integer.class)).isEqualTo(2);
    }
    /**
     * Mô phỏng EntityManager đã đọc quyền như controller/OEIV: role cũ đang managed.
     * Transaction độc lập thu hồi quyền trước khi service lấy khóa; kiểm lại phải thấy role mới và từ chối.
     * Không mock ProjectSecurity trong case này; dùng PostgreSQL thật và cùng persistence context cho precheck/service.
     */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"role","remove"})
    void memberWriteRejectsRevokedRoleAlreadyLoadedInPersistenceContext(String operation) {
        var oldRole=roleRows.saveAndFlush(Fixtures.role(0,"PROJECT_MANAGER"));
        var newRole=roleRows.saveAndFlush(Fixtures.role(0,"DEVELOPER"));
        for(String name:List.of("ADD_MEMBER","DELETE_MEMBER")) {
            int permissionId=jdbc.queryForObject("insert into permissions(permission_name) values (?) returning permission_id",Integer.class,name);
            jdbc.update("insert into role_permissions(role_id,permission_id) values (?,?)",oldRole.getRoleId(),permissionId);
        }
        project.setLead(null);project=projects.saveAndFlush(project);
        ProjectMember actor=new ProjectMember();actor.setId(new ProjectMemberId(project.getProjectId(),caller.getUserId()));actor.setProject(project);actor.setUser(caller);actor.setRole(oldRole);members.saveAndFlush(actor);
        var target=Fixtures.user(0);target.setEmail("member-revoked-target@test.invalid");target=users.saveAndFlush(target);
        int targetId=target.getUserId(), projectId=project.getProjectId(), actorId=caller.getUserId();
        {
            var member=new ProjectMember();member.setId(new ProjectMemberId(projectId,targetId));member.setProject(project);member.setUser(target);member.setRole(newRole);members.saveAndFlush(member);
        }
        var realSecurity=new ProjectSecurity(members,permissionLinks,projects,new com.example.jira.security.GlobalSecurity(roleAssignments));
        Object serviceTarget=AopTestUtils.getUltimateTargetObject(memberService);
        ReflectionTestUtils.setField(serviceTarget,"projectSecurity",realSecurity);
        try {
            new TransactionTemplate(manager).execute(outer -> {
                assertThat(realSecurity.hasPermission(projectId,PermissionName.ADD_MEMBER)).isTrue();
                var otherTransaction=new TransactionTemplate(manager);
                otherTransaction.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                otherTransaction.execute(status->{jdbc.update("update project_members set role_id=? where project_id=? and user_id=?",newRole.getRoleId(),projectId,actorId);return null;});
                assertThatThrownBy(()->{
                    if(operation.equals("role"))memberService.updateRole(projectId,targetId,newRole.getRoleId());
                    else memberService.removeMember(projectId,targetId);
                }).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
                // Service bị từ chối đánh dấu transaction chung rollback-only; test chủ động rollback thay vì commit nó.
                outer.setRollbackOnly();
                return true;
            });
            assertThat(jdbc.queryForObject("select count(*) from audit_logs",Integer.class)).isZero();
        } finally {ReflectionTestUtils.setField(serviceTarget,"projectSecurity",security);}
    }

    // Disable chặn login/refresh; mở lại vẫn cần đăng nhập mới, token cũ không sống lại.
    @Test void disabledAccountCannotLoginOrRefreshAndReservedRoleCannotBeChanged() {
        UserRole admin=makeAdmin(caller); var target=Fixtures.user(0); target.setEmail("disabled@test.invalid"); target.setPasswordHash(encoder.encode("old-password")); target=users.saveAndFlush(target);
        var token=refreshService.createRefreshToken(target); accounts.enabled(target.getUserId(),false);
        var login=new com.example.jira.dto.auth.LoginRequestDTO(); login.setEmail(target.getEmail()); login.setPassword("old-password");
        assertThatThrownBy(() -> authService.login(login)).isInstanceOf(org.springframework.security.authentication.DisabledException.class);
        assertThatThrownBy(() -> authService.refreshToken(token.getTokenValue())).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        accounts.enabled(target.getUserId(),true); assertThat(users.findById(target.getUserId()).orElseThrow().getAuthVersion()).isEqualTo(2);
        assertThat(tokens.findByTokenValue(token.getTokenValue()).orElseThrow().isRevoked()).isTrue();
        var rename=new com.example.jira.dto.user_role.UserRoleRequest(); rename.setRoleName("RENAMED");
        assertThatThrownBy(() -> roleService.updateRole(admin.getRoleId(),rename)).isInstanceOf(com.example.jira.exception.ConflictException.class);
        assertThatThrownBy(() -> roleService.deleteRole(admin.getRoleId())).isInstanceOf(com.example.jira.exception.ConflictException.class);
    }
    // Hai assignment admin của cùng một người vẫn chỉ là một admin hoạt động.
    @Test void legacyDuplicateAdminRolesCannotBypassLastUserProtection() {
        makeAdmin(caller); UserRole alias=roleRows.saveAndFlush(Fixtures.role(0,"system_admin"));
        var assignment=new UserRoleAssignment(); assignment.setId(new UserRoleAssignmentId(caller.getUserId(),alias.getRoleId())); assignment.setUser(caller); assignment.setRole(alias); roleAssignments.saveAndFlush(assignment);
        assertThat(roleAssignments.countEnabledAdmins()).isEqualTo(1);
        assertThatThrownBy(() -> accounts.enabled(caller.getUserId(),false)).isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
        assertThat(users.findById(caller.getUserId()).orElseThrow().isEnabled()).isTrue();
    }
    // Hai sửa cùng version chỉ một thành công; version trả ra đúng DB, stale delete không được xóa bản mới.
    @Test void concurrentCommentEditsUseVersionAndKeepAudit() throws Exception {
        var issue=persistedIssue(); when(security.hasPermission(project.getProjectId(),PermissionName.VIEW_PROJECT)).thenReturn(true);
        var body=new com.example.jira.dto.issue.CreateCommentRequest(); body.setCommentText("Original");
        var created=commentService.addComment(issue.getIssueId(),body); int callerId=caller.getUserId();
        var results=race(() -> { Fixtures.login(callerId);
            try { return outcome(() -> commentService.updateComment(issue.getIssueId(),created.getCommentId(),new com.example.jira.dto.issue.UpdateCommentRequest("Edited",created.getVersion()))); }
            finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
        });
        assertOneSuccessAndConflict(results); var current=commentRows.findById(created.getCommentId()).orElseThrow(); assertThat(current.getVersion()).isEqualTo(1); assertThat(current.getCommentText()).isEqualTo("Edited");
        assertThatThrownBy(() -> commentService.deleteComment(issue.getIssueId(),created.getCommentId(),0L)).isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
        commentService.deleteComment(issue.getIssueId(),created.getCommentId(),1L);
        assertThat(commentRows.count()).isZero(); assertThat(jdbc.queryForObject("select count(*) from audit_logs where entity_type='COMMENT'",Integer.class)).isEqualTo(3);
    }
    // Comment/audit đã flush vẫn rollback cả hai khi bước ghi audit thất bại.
    @Test void failedCommentAuditRollsBackTextAndVersion() {
        var issue=persistedIssue(); when(security.hasPermission(project.getProjectId(),PermissionName.VIEW_PROJECT)).thenReturn(true);
        var body=new com.example.jira.dto.issue.CreateCommentRequest(); body.setCommentText("Original"); var created=commentService.addComment(issue.getIssueId(),body);
        var factory=new ProxyFactory(); factory.setInterfaces(com.example.jira.service.AuditLogService.class); factory.setTarget(auditService);
        factory.addAdvice((MethodInterceptor) invocation -> { invocation.proceed(); em.flush(); throw new IllegalStateException("comment audit failed"); });
        Object target=AopTestUtils.getUltimateTargetObject(commentService); ReflectionTestUtils.setField(target,"audit",factory.getProxy());
        try {
            assertThatThrownBy(() -> commentService.updateComment(issue.getIssueId(),created.getCommentId(),new com.example.jira.dto.issue.UpdateCommentRequest("Changed",0L))).hasMessageContaining("comment audit failed");
            var current=commentRows.findById(created.getCommentId()).orElseThrow(); assertThat(current.getCommentText()).isEqualTo("Original"); assertThat(current.getVersion()).isZero();
            assertThat(jdbc.queryForObject("select count(*) from audit_logs where action='UPDATE_COMMENT'",Integer.class)).isZero();
        } finally { ReflectionTestUtils.setField(target,"audit",auditService); }
    }
    // Add giữ khóa project trước insert; delete phải chờ rồi dọn cả comment vừa commit, không có row mồ côi.
    @Test void issueDeletionWaitsForConcurrentCommentCreation() throws Exception {
        var issue=persistedIssue(); when(security.hasPermission(project.getProjectId(),PermissionName.VIEW_PROJECT)).thenReturn(true);
        var held=new CountDownLatch(1); var release=new CountDownLatch(1); var deleteAttempt=new CountDownLatch(1);
        var reader=new ProxyFactory(); reader.setInterfaces(ProjectRepository.class); reader.setTarget(projects);
        reader.addAdvice((MethodInterceptor) invocation -> { Object result=invocation.proceed(); if (invocation.getMethod().getName().equals("findByIdForUpdate")) { held.countDown(); if (!release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("comment lock timeout"); } return result; });
        var writer=new ProxyFactory(); writer.setInterfaces(ProjectRepository.class); writer.setTarget(projects);
        writer.addAdvice((MethodInterceptor) invocation -> { if (invocation.getMethod().getName().equals("findByIdForUpdate")) deleteAttempt.countDown(); return invocation.proceed(); });
        Object commentTarget=AopTestUtils.getUltimateTargetObject(commentService),deleteTarget=AopTestUtils.getUltimateTargetObject(issueQueryService);
        ReflectionTestUtils.setField(commentTarget,"projects",reader.getProxy()); ReflectionTestUtils.setField(deleteTarget,"projects",writer.getProxy());
        var pool=Executors.newFixedThreadPool(2); int userId=caller.getUserId();
        try {
            var add=pool.submit(() -> { Fixtures.login(userId); try { var request=new com.example.jira.dto.issue.CreateCommentRequest(); request.setCommentText("Concurrent"); return commentService.addComment(issue.getIssueId(),request); } finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); } });
            assertThat(held.await(10,TimeUnit.SECONDS)).isTrue();
            var delete=pool.submit(() -> { Fixtures.login(userId); try { issueQueryService.delete(issue.getIssueId(),issue.getVersion()); } finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); } });
            assertThat(deleteAttempt.await(10,TimeUnit.SECONDS)).isTrue(); assertThatThrownBy(() -> delete.get(200,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            release.countDown(); assertThat(add.get(10,TimeUnit.SECONDS).getCommentId()).isPositive(); delete.get(10,TimeUnit.SECONDS);
            assertThat(issues.count()).isZero(); assertThat(commentRows.count()).isZero();
        } finally {
            release.countDown(); pool.shutdownNow(); pool.awaitTermination(10,TimeUnit.SECONDS);
            ReflectionTestUtils.setField(commentTarget,"projects",projects); ReflectionTestUtils.setField(deleteTarget,"projects",projects);
        }
    }
    // Bulk read chỉ tác động inbox hiện tại; gọi lại là no-op và không xóa thông báo người khác.
    @Test void inboxBulkReadAndDeleteRespectRecipient() {
        var other=Fixtures.user(0); other.setEmail("inbox-other@test.invalid"); other=users.saveAndFlush(other);
        var mine=new Notification(); mine.setUser(caller); mine=notificationRows.saveAndFlush(mine);
        var second=new Notification(); second.setUser(caller); notificationRows.saveAndFlush(second);
        var foreign=new Notification(); foreign.setUser(other); foreign=notificationRows.saveAndFlush(foreign);
        assertThat(inbox.unreadCount()).isEqualTo(2); assertThat(inbox.readAll()).isEqualTo(2); assertThat(inbox.readAll()).isZero(); assertThat(inbox.unreadCount()).isZero();
        assertThat(notificationRows.countByUser_UserIdAndReadFalse(other.getUserId())).isEqualTo(1);
        int foreignId=foreign.getNotificationId(); assertThatThrownBy(() -> inbox.delete(foreignId)).isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,e -> assertThat(e.getStatusCode().value()).isEqualTo(403));
        inbox.delete(mine.getNotificationId()); assertThat(notificationRows.findById(foreignId)).isPresent(); assertThat(users.count()).isEqualTo(2);
    }
    // SQL audit giữ actor null, count/page cùng filter; overview đếm dữ liệu thật và admin gate chặn user thường.
    @Test void auditSearchAndOverviewAreScopedToAdministrators() {
        makeAdmin(caller);
        tx(() -> {
            for (int day=1; day<=3; day++) {
                var log=new AuditLog(); log.setAction("CREATE"); log.setEntityType(day==3?EntityType.ISSUE:EntityType.PROJECT); log.setEntityId(project.getProjectId());
                log.setUser(day==2?null:caller); log.setCreatedAt(java.time.LocalDateTime.of(2026,1,day,0,0)); log.setDescription("Test"); em.persist(log);
            } return null;
        });
        var request=new com.example.jira.dto.audit.AuditSearchRequest(); request.setEntityType(EntityType.PROJECT); request.setEntityId(project.getProjectId()); request.setAction("create");
        request.setCreatedFrom(java.time.LocalDateTime.of(2026,1,1,0,0)); request.setCreatedTo(java.time.LocalDateTime.of(2026,1,4,0,0)); request.setSize(1);
        var page=adminQueries.audit(request); assertThat(page.totalItems()).isEqualTo(2); assertThat(page.totalPages()).isEqualTo(2); assertThat(page.items()).singleElement().satisfies(log -> assertThat(log.actorId()).isNull());
        request.setActorId(caller.getUserId()); assertThat(adminQueries.audit(request).totalItems()).isEqualTo(1);
        persistedSprint(SprintState.ACTIVE); persistedSprint(SprintState.CLOSED); var overview=adminQueries.overview();
        assertThat(overview.users()).isEqualTo(1); assertThat(overview.enabledAdmins()).isEqualTo(1); assertThat(overview.projects()).isEqualTo(1); assertThat(overview.activeSprints()).isEqualTo(1); assertThat(overview.closedSprints()).isEqualTo(1);
        var other=Fixtures.user(0); other.setEmail("audit-denied@test.invalid"); other=users.saveAndFlush(other); Fixtures.login(other.getUserId());
        assertThatThrownBy(adminQueries::overview).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThatThrownBy(() -> adminQueries.audit(new com.example.jira.dto.audit.AuditSearchRequest())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }
    /** Thử SQL 014 độc lập với Hibernate DDL: dữ liệu chắc chắn được backfill, snapshot có sẵn không bị ghi đè. */
    @Test void auditMigrationBackfillsOnlyTrustedLegacyScopeAndRepeats() throws Exception {
        var issue = persistedIssue();
        int id = issue.getIssueId(), scope = project.getProjectId();
        jdbc.update("update issues set created_at='2026-01-01' where issue_id=?", id);
        String sql = java.nio.file.Files.readString(java.nio.file.Path.of("scripts/migrations/014_audit_project_scope.sql"));
        tx(() -> {
            jdbc.execute("create schema audit_migration");
            jdbc.execute("create table audit_migration.audit_logs (like public.audit_logs including identity)");
            jdbc.execute("alter table audit_migration.audit_logs drop column project_id");
            jdbc.execute("set local search_path to audit_migration, public");
            jdbc.update("""
                insert into audit_logs(action,entity_type,entity_id,created_at) values
                  ('OLD_ISSUE','ISSUE',?,'2026-01-02'), ('TOO_EARLY','ISSUE',?,'2025-01-01'),
                  ('MISSING','ISSUE',2147483647,'2026-01-02'), ('DELETED_PROJECT','PROJECT',2147483647,'2026-01-02'),
                  ('USER_CHANGE','USER',?,'2026-01-02'), ('LEGACY_NULL','PROJECT',null,'2026-01-02')
                """, id,id,scope);
            jdbc.execute(sql);
            assertThat(jdbc.queryForObject("select project_id from audit_logs where action='OLD_ISSUE'",Integer.class)).isEqualTo(scope);
            assertThat(jdbc.queryForObject("select project_id from audit_logs where action='DELETED_PROJECT'",Integer.class)).isEqualTo(Integer.MAX_VALUE);
            assertThat(jdbc.queryForObject("select count(*) from audit_logs where project_id is null",Integer.class)).isEqualTo(4);
            jdbc.update("update audit_logs set project_id=987 where action='OLD_ISSUE'");
            jdbc.execute(sql);
            assertThat(jdbc.queryForObject("select project_id from audit_logs where action='OLD_ISSUE'",Integer.class)).isEqualTo(987);
            assertThat(jdbc.queryForObject("select count(*) from pg_indexes where schemaname=current_schema() and indexname='ix_audit_project_order'",Integer.class)).isEqualTo(1);
            jdbc.execute("drop schema audit_migration cascade");
            return null;
        });
    }

    /** Hai project có cùng ID entity khác loại; count/page phải lấy cùng scope, kể cả khi entity không còn. */
    @Test void auditProjectUsesSnapshotForPageCountAndNullableActor() {
        int scope=project.getProjectId();
        var second=Fixtures.project(0); second.setLead(caller); second.setProjectKey("AUD2"); second=projects.saveAndFlush(second);
        int other=second.getProjectId();
        var time=java.time.LocalDateTime.of(2026,1,2,12,0);
        jdbc.update("""
            insert into audit_logs(action,entity_type,entity_id,project_id,user_id,created_at) values
            ('DELETE','ISSUE',7,?,?,?), ('DELETE','ISSUE',7,?,null,?),
            ('DELETE','SPRINT',7,?,null,?), ('DELETE','ISSUE',7,?,null,?),
            ('DELETE','ISSUE',7,null,null,?), ('DELETE','ROLE',7,null,null,?)
            """,scope,caller.getUserId(),time,scope,time,scope,time,other,time,time,time);
        var request=new com.example.jira.dto.audit.AuditSearchRequest();
        request.setEntityType(EntityType.ISSUE); request.setEntityId(7); request.setSize(1); request.setAction(" delete ");
        var first=projectAudit.audit(scope,request);
        assertThat(first.totalItems()).isEqualTo(2);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.items()).singleElement().satisfies(row -> {assertThat(row.projectId()).isEqualTo(scope);assertThat(row.actorId()).isNull();});
        request.setPage(1);
        assertThat(projectAudit.audit(scope,request).items()).singleElement().satisfies(row -> {
            assertThat(row.actorId()).isEqualTo(caller.getUserId());assertThat(row.auditId()).isLessThan(first.items().get(0).auditId());
        });
        request.setPage(0);request.setSystemOnly(true);
        assertThat(projectAudit.audit(scope,request).totalItems()).isEqualTo(1);
        request.setProjectId(other);
        assertThatThrownBy(() -> projectAudit.audit(scope,request)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        request.setProjectId(null);request.setActorId(caller.getUserId());
        assertThatThrownBy(() -> projectAudit.audit(scope,request)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    // Mô phỏng dữ liệu cũ có version null/varchar ngắn rồi kiểm backfill và lưu text dài hơn 255 ký tự.
    @Test void collaborationMigrationBackfillsVersionAndWidensCommentText() throws Exception {
        var issue=persistedIssue(); jdbc.execute("alter table issue_comments alter column version drop not null"); jdbc.execute("alter table issue_comments alter column comment_text type varchar(255)");
        jdbc.update("insert into issue_comments(issue_id,comment_text,version) values (?,?,null)",issue.getIssueId(),"Legacy");
        String sql=java.nio.file.Files.readString(java.nio.file.Path.of("scripts/migrations/006_collaboration_indexes.sql")); jdbc.execute(sql); jdbc.execute(sql);
        assertThat(jdbc.queryForObject("select version from issue_comments limit 1",Long.class)).isZero();
        when(security.hasPermission(project.getProjectId(),PermissionName.VIEW_PROJECT)).thenReturn(true);
        var body=new com.example.jira.dto.issue.CreateCommentRequest(); body.setCommentText("x".repeat(600)); var created=commentService.addComment(issue.getIssueId(),body);
        assertThat(created.getCommentText()).hasSize(600); assertThat(commentService.getCommentsByIssue(issue.getIssueId())).anySatisfy(value -> { assertThat(value.getCommentText()).isEqualTo("Legacy"); assertThat(value.getUserId()).isNull(); });
    }
    private UserRole makeAdmin(User user) {
        UserRole role=roleRows.findByRoleName("SYSTEM_ADMIN").orElseGet(() -> roleRows.saveAndFlush(Fixtures.role(0,"SYSTEM_ADMIN")));
        var assignment=new UserRoleAssignment(); assignment.setId(new UserRoleAssignmentId(user.getUserId(),role.getRoleId())); assignment.setUser(user); assignment.setRole(role); assignment.setAssignedAt(java.time.LocalDateTime.now()); roleAssignments.saveAndFlush(assignment); return role;
    }
    // Migration lặp giữ dữ liệu cũ; bytea mới lưu và tải lại đúng byte, không dùng Cloudinary hoặc file ngoài DB.
    @Test void attachmentMetadataMigrationAndLocalUploadPreserveLegacyValues() throws Exception {
        Issue issue=persistedIssue();
        var legacy=new IssueAttachment();legacy.setIssue(issue);legacy.setUser(caller);legacy.setFilePath("https://example.invalid/legacy");attachmentRows.saveAndFlush(legacy);
        for(String name:List.of("007_attachment_metadata.sql","008_attachment_local_content.sql")){
            String sql=java.nio.file.Files.readString(java.nio.file.Path.of("scripts/migrations/"+name));jdbc.execute(sql);jdbc.execute(sql);
        }
        assertThat(attachmentRows.findById(legacy.getAttachmentId()).orElseThrow().getFileName()).isNull();
        var file=new org.springframework.mock.web.MockMultipartFile("file","tài liệu.txt","text/plain",new byte[]{1,2,3});
        var response=attachmentService.uploadAttachment(issue.getIssueId(),file);
        var saved=attachmentRows.findById(response.getAttachmentId()).orElseThrow();
        assertThat(saved.getFileName()).isEqualTo("tài liệu.txt");assertThat(saved.getFileSize()).isEqualTo(3L);
        assertThat(saved.getStorageType()).isEqualTo("LOCAL_DB");assertThat(attachmentContentRows.count()).isEqualTo(1);
        assertThat(attachmentService.download(issue.getIssueId(),saved.getAttachmentId()).content()).isEqualTo(new byte[]{1,2,3});
    }
    // Ném lỗi sau khi xóa content trong outer transaction: cả metadata lẫn bytea phải còn nguyên sau rollback.
    @Test void attachmentDeleteRollbackRestoresBothMetadataAndBytes() {
        var issue=persistedIssue();var file=new org.springframework.mock.web.MockMultipartFile("file","a.txt","text/plain",new byte[]{1});
        var saved=attachmentService.uploadAttachment(issue.getIssueId(),file);
        assertThatThrownBy(()->tx(()->{attachmentService.deleteAttachment(saved.getAttachmentId());throw new IllegalStateException("rollback delete");})).hasMessageContaining("rollback delete");
        assertThat(attachmentRows.findById(saved.getAttachmentId())).isPresent();assertThat(attachmentContentRows.count()).isEqualTo(1);
        assertThat(attachmentService.download(issue.getIssueId(),saved.getAttachmentId()).content()).isEqualTo(new byte[]{1});
    }
    // Rollback sau upload không để lại metadata hoặc nội dung rời; hai bảng cùng PostgreSQL transaction.
    @Test void attachmentUploadRollbackRemovesBothRows() {
        var issue=persistedIssue();var file=new org.springframework.mock.web.MockMultipartFile("file","a.txt","text/plain",new byte[]{1});
        assertThatThrownBy(()->tx(()->{attachmentService.uploadAttachment(issue.getIssueId(),file);throw new IllegalStateException("rollback upload");})).hasMessageContaining("rollback upload");
        assertThat(attachmentRows.count()).isZero();assertThat(attachmentContentRows.count()).isZero();
    }
    // Hai lượt xóa một file local: khóa project/refresh cho đúng một lượt thành công, cả hai bảng cuối cùng rỗng.
    @Test void simultaneousLocalAttachmentDeletionKeepsRowsConsistent() throws Exception {
        var issue=persistedIssue();var file=new org.springframework.mock.web.MockMultipartFile("file","a.txt","text/plain",new byte[]{1});
        var saved=attachmentService.uploadAttachment(issue.getIssueId(),file);
        var results=race(()->{Fixtures.login(caller.getUserId());try{return outcome(()->{attachmentService.deleteAttachment(saved.getAttachmentId());return true;});}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}});
        assertThat(results.stream().filter(r->r.failure()==null).count()).isEqualTo(1);assertThat(attachmentRows.count()).isZero();assertThat(attachmentContentRows.count()).isZero();
    }

    // Migration chạy hai lần không đổi dữ liệu; DB giữ tối đa một default và một cạnh cùng hướng.
    @Test void configurationMigrationIsRepeatableAndConstraintsAreEnforced() throws Exception {
        String sql=java.nio.file.Files.readString(java.nio.file.Path.of("scripts/migrations/009_configuration_integrity.sql"));jdbc.execute(sql);jdbc.execute(sql);
        var a=new IssueType();a.setTypeName("Task");a=types.saveAndFlush(a);
        var b=new IssueType();b.setTypeName("Bug");b=types.saveAndFlush(b);
        projectTypes.saveAndFlush(new ProjectIssueType(new ProjectIssueTypeId(project.getProjectId(),a.getIssueTypeId()),project,a,true));
        int id=b.getIssueTypeId();
        assertThatThrownBy(()->projectTypes.saveAndFlush(new ProjectIssueType(new ProjectIssueTypeId(project.getProjectId(),id),project,types.findById(id).orElseThrow(),true)))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(projectTypes.findByProject_ProjectId(project.getProjectId())).hasSize(1);
    }
    // Xóa danh mục chưa dùng dọn cả cờ mặc định legacy trong cùng transaction.
    @Test void removeUnusedCatalogTypeDeletesLegacyLinks() {
        makeAdmin(caller);var t=new IssueType();t.setTypeName("Unused");t=types.saveAndFlush(t);int id=t.getIssueTypeId();
        projectTypes.saveAndFlush(new ProjectIssueType(new ProjectIssueTypeId(project.getProjectId(),id),project,t,true));
        configurationCatalog.deleteIssueType(id);
        assertThat(projectTypes.existsById(new ProjectIssueTypeId(project.getProjectId(),id))).isFalse();
        assertThat(types.existsById(id)).isFalse();
    }
    // Lỗi DB sau khi dọn liên kết phải rollback, khôi phục cả loại và cờ legacy cũ.
    @Test void catalogDeleteFailureRestoresLegacyLinks() {
        makeAdmin(caller);var t=new IssueType();t.setTypeName("Rejected");t=types.saveAndFlush(t);int id=t.getIssueTypeId();
        projectTypes.saveAndFlush(new ProjectIssueType(new ProjectIssueTypeId(project.getProjectId(),id),project,t,true));
        jdbc.execute("create function regression_reject_type_delete() returns trigger language plpgsql as $$ begin raise exception 'test delete failure'; end $$");
        jdbc.execute("create trigger regression_reject_type_delete before delete on issue_types for each row execute function regression_reject_type_delete()");
        try {
            assertThatThrownBy(()->configurationCatalog.deleteIssueType(id)).isInstanceOf(RuntimeException.class).hasStackTraceContaining("test delete failure");
            assertThat(projectTypes.findById(new ProjectIssueTypeId(project.getProjectId(),id)).orElseThrow().isDefault()).isTrue();
            assertThat(types.existsById(id)).isTrue();
        } finally {jdbc.execute("drop trigger regression_reject_type_delete on issue_types");jdbc.execute("drop function regression_reject_type_delete()");}
    }
    // API cũ không còn ghi: gọi đồng thời vẫn trả410 và không thay cờ trong DB.
    @Test void simultaneousRetiredDefaultsNeverWrite() throws Exception {
        var t=new IssueType();t.setTypeName("Bug");t=types.saveAndFlush(t);int id=t.getIssueTypeId();
        projectTypes.saveAndFlush(new ProjectIssueType(new ProjectIssueTypeId(project.getProjectId(),id),project,t,true));
        var results=race(()->{Fixtures.login(caller.getUserId());try{return outcome(()->{configurationTypes.setDefaultIssueType(project.getProjectId(),id);return true;});}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}});
        assertThat(results).allMatch(r->r.failure() instanceof org.springframework.web.server.ResponseStatusException e&&e.getStatusCode().value()==410);
        assertThat(projectTypes.findById(new ProjectIssueTypeId(project.getProjectId(),id)).orElseThrow().isDefault()).isTrue();
    }
    // Khởi tạo Task lặp không đổi ID; mặc định Bug legacy không được ảnh hưởng danh mục project.
    @Test void taskInitializationAndSharedCatalogIgnoreLegacyDefaults() {
        tx(()->{types.ensureTask();types.ensureTask();return true;});
        var task=types.findAll().stream().filter(t->t.getTypeName().equals("Task")).findFirst().orElseThrow();
        var bug=new IssueType();bug.setTypeName("Bug");bug=types.saveAndFlush(bug);
        projectTypes.saveAndFlush(new ProjectIssueType(new ProjectIssueTypeId(project.getProjectId(),bug.getIssueTypeId()),project,bug,true));
        var rows=configurationTypes.getProjectIssueTypes(project.getProjectId());
        assertThat(rows).hasSize(2);
        assertThat(rows).filteredOn(com.example.jira.dto.issue.issue_type.ProjectIssueTypeResponse::isDefault).extracting(com.example.jira.dto.issue.issue_type.ProjectIssueTypeResponse::getIssueTypeId).containsExactly(task.getIssueTypeId());
        assertThat(projectTypes.count()).isEqualTo(1);
    }

    // Hai lượt tạo cùng cạnh chỉ một ghi thành công; unique DB bảo vệ cả khi hai exists cùng đọc false.
    @Test void simultaneousWorkflowCreationCannotDuplicateEdge() throws Exception {
        makeAdmin(caller);var a=statuses.saveAndFlush(Fixtures.status(0,"Todo",StatusCategory.TO_DO));var b=statuses.saveAndFlush(Fixtures.status(0,"Doing",StatusCategory.IN_PROGRESS));
        var request=new com.example.jira.dto.workflow.WorkflowRuleRequest();request.setFromStatusId(a.getStatusId());request.setToStatusId(b.getStatusId());
        var results=race(()->{Fixtures.login(caller.getUserId());try{return outcome(()->configurationWorkflow.createRule(request));}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}});
        assertThat(results.stream().filter(r->r.failure()==null).count()).isEqualTo(1);assertThat(workflow.count()).isEqualTo(1);
        Fixtures.login(caller.getUserId());assertThat(configurationWorkflow.getAllRules()).hasSize(1);
    }
    // Status nhóm cố định và bulk delete type không cascade cấu hình project; kiểm dữ liệu thật sau lỗi.
    @Test void immutableCategoryAndTypeReferencesSurviveRejectedWrites() {
        makeAdmin(caller);var row=statuses.saveAndFlush(Fixtures.status(0,"Done",StatusCategory.DONE));
        var request=new com.example.jira.dto.issue.issue_status.IssueStatusRequest();request.setStatusName("Reopened");request.setStatusCategory(StatusCategory.TO_DO);
        assertThatThrownBy(()->configurationStatus.updateStatus(row.getStatusId(),request)).isInstanceOf(com.example.jira.exception.ConflictException.class);
        assertThat(statuses.findById(row.getStatusId()).orElseThrow().getStatusCategory()).isEqualTo(StatusCategory.DONE);
        var t=new IssueType();t.setTypeName("Task");t=types.saveAndFlush(t);projectTypes.saveAndFlush(new ProjectIssueType(new ProjectIssueTypeId(project.getProjectId(),t.getIssueTypeId()),project,t,false));int id=t.getIssueTypeId();
        assertThatThrownBy(()->configurationCatalog.deleteIssueType(id)).isInstanceOf(com.example.jira.exception.ConflictException.class);
        assertThat(projectTypes.count()).isEqualTo(1);assertThat(types.existsById(id)).isTrue();
    }


    // Query thật phân trang users trước batch role/count; ký tự wildcard là nội dung cần tìm.
    @Test void adminUserPagesKeepGlobalRolesMembershipsAndLiteralSearchSeparate() {
        makeAdmin(caller);
        var a=Fixtures.user(0);a.setUserName("Alpha_% person");a.setEmail("alpha@test.invalid");a=users.saveAndFlush(a);
        var b=Fixtures.user(0);b.setUserName("ALPHA ordinary");b.setEmail("ordinary@test.invalid");b.setEnabled(false);b=users.saveAndFlush(b);
        var role=roleRows.saveAndFlush(Fixtures.role(0,"DEVELOPER"));makeAdmin(a);
        var assignment=new UserRoleAssignment();assignment.setId(new UserRoleAssignmentId(a.getUserId(),role.getRoleId()));assignment.setUser(a);assignment.setRole(role);roleAssignments.saveAndFlush(assignment);
        var member=new ProjectMember();member.setId(new ProjectMemberId(project.getProjectId(),a.getUserId()));member.setProject(project);member.setUser(a);member.setRole(role);members.saveAndFlush(member);
        var filter=new com.example.jira.dto.admin.AdminUserSearch();filter.setKeyword("alpha");filter.setSize(1);
        var page=adminDirectory.search(filter);assertThat(page.totalItems()).isEqualTo(2);assertThat(page.items()).hasSize(1);assertThat(page.totalPages()).isEqualTo(2);
        filter.setEnabled(true);var enabled=adminDirectory.search(filter);assertThat(enabled.totalItems()).isEqualTo(1);
        var row=enabled.items().get(0);assertThat(row.roles()).hasSize(2);assertThat(row.projectMembershipCount()).isEqualTo(1);assertThat(row.userId()).isEqualTo(a.getUserId());
        filter.setEnabled(null);filter.setKeyword("_%");assertThat(adminDirectory.search(filter).totalItems()).isEqualTo(1);
        assertThat(adminDirectory.get(a.getUserId()).roles()).hasSize(2);
    }
    // Không admin dừng trước dữ liệu target; quyền role tại project không tạo quyền quản trị toàn hệ thống.
    @Test void adminDirectoryRequiresGlobalAdmin() {
        assertThatThrownBy(()->adminDirectory.search(new com.example.jira.dto.admin.AdminUserSearch())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThatThrownBy(()->adminDirectory.get(caller.getUserId())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }
    // FETCH graph bỏ collection EAGER; số query cố định khi một trang tăng từ3 lên12 user có assignment.
    @Test void adminDirectoryDoesNotLoadEagerRolesPerUserInPage() {
        makeAdmin(caller);var role=roleRows.findByRoleName("SYSTEM_ADMIN").orElseThrow();
        for(int n=0;n<12;n++){var u=Fixtures.user(0);u.setEmail("batch"+n+"@test.invalid");u.setUserName("batch"+n);u=users.saveAndFlush(u);
            var link=new UserRoleAssignment();link.setId(new UserRoleAssignmentId(u.getUserId(),role.getRoleId()));link.setUser(u);link.setRole(role);roleAssignments.saveAndFlush(link);}
        var statistics=em.getEntityManagerFactory().unwrap(org.hibernate.SessionFactory.class).getStatistics();boolean previous=statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        try {
            var filter=new com.example.jira.dto.admin.AdminUserSearch();filter.setSize(3);statistics.clear();adminDirectory.search(filter);long small=statistics.getPrepareStatementCount();
            filter.setSize(12);statistics.clear();adminDirectory.search(filter);long large=statistics.getPrepareStatementCount();
            assertThat(large).isLessThanOrEqualTo(small+1);
        } finally {statistics.setStatisticsEnabled(previous);}
    }

    // Các helper chỉ tạo fixture đã commit trong DB test; không thay thuật toán production.
    private Sprint persistedSprint(SprintState state) {
        var sprint = new Sprint(); sprint.setProject(project); sprint.setState(state); return sprints.saveAndFlush(sprint);
    }
    private Issue additionalIssue(int number) {
        var issue = new Issue(); issue.setProject(project); issue.setSummary("Task " + number);
        issue.setIssueNumber(number); issue.setIssueKey("P0-" + number); return issues.saveAndFlush(issue);
    }
    private void saveLink(Sprint sprint, Issue issue) {
        var link = new SprintIssue(); link.setId(new SprintIssueId(sprint.getSprintId(),issue.getIssueId()));
        link.setSprint(sprint); link.setIssue(issue); backlog.saveAndFlush(link);
    }
    // Ghi issue tối thiểu hợp lệ; không cần assignee/cha vì các cột này cho phép null.
    private Issue persistedIssue() {
        var i = new Issue(); i.setProject(project); i.setReporter(caller); i.setSummary("Task");
        i.setIssueKey("P0-1"); i.setIssueNumber(1); return issues.saveAndFlush(i);
    }
    private Board persistedBoard(String name) { var b = new Board(); b.setProject(project); b.setBoardName(name); return boards.saveAndFlush(b); }
    private BoardColumn persistedColumn(Board b, String name, int position) {
        var c = new BoardColumn(); c.setBoard(b); c.setColumnName(name); c.setPosition(position); return columns.saveAndFlush(c);
    }
    // Mỗi lời gọi tạo transaction độc lập, không dùng transaction tự rollback của DataJpaTest.


    /** Role đang dùng ở project hoặc global legacy bị409, không tự gỡ assignment để xóa role. */
    @Test void assignedRoleCannotBeDeletedAndRoleNameKeepsMembership(){
        makeAdmin(caller);var r=roleRows.saveAndFlush(Fixtures.role(0,"CUSTOM"));
        var member=new ProjectMember();member.setId(new ProjectMemberId(project.getProjectId(),caller.getUserId()));member.setProject(project);member.setUser(caller);member.setRole(r);members.saveAndFlush(member);
        var request=new com.example.jira.dto.user_role.UserRoleRequest();request.setRoleName("CUSTOM_NEW");roleService.updateRole(r.getRoleId(),request);
        assertThatThrownBy(()->roleService.deleteRole(r.getRoleId())).isInstanceOf(com.example.jira.exception.ConflictException.class);
        assertThat(members.count()).isEqualTo(1);
        members.deleteAll();members.flush();
        var a=new UserRoleAssignment();a.setId(new UserRoleAssignmentId(caller.getUserId(),r.getRoleId()));a.setRole(r);a.setUser(caller);roleAssignments.saveAndFlush(a);
        assertThatThrownBy(()->roleService.deleteRole(r.getRoleId())).isInstanceOf(com.example.jira.exception.ConflictException.class);
        accounts.revokeRole(caller.getUserId(),r.getRoleId());roleService.deleteRole(r.getRoleId());
        assertThat(roleRows.existsById(r.getRoleId())).isFalse();
    }
    /** Hai admin cùng tạo tên canonical chung chỉ một người lưu; log cũng chỉ có một CREATE_ROLE. */
    @Test void concurrentRoleCreateSerializesAndAuditsOnce() throws Exception {
        makeAdmin(caller);var second=Fixtures.user(0);second.setEmail("role-race-admin@test.invalid");second=users.saveAndFlush(second);makeAdmin(second);
        var ids=List.of(caller.getUserId(),second.getUserId());var index=new java.util.concurrent.atomic.AtomicInteger();
        var request=new com.example.jira.dto.user_role.UserRoleRequest();request.setRoleName("race_role");
        var results=race(()->{Fixtures.login(ids.get(index.getAndIncrement()));try{return outcome(()->roleService.createRole(request));}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}});
        assertThat(results.stream().filter(r->r.failure()==null).count()).isEqualTo(1);
        assertThat(results.stream().filter(r->r.failure() instanceof com.example.jira.exception.ConflictException).count()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action='CREATE_ROLE'",Integer.class)).isEqualTo(1);
    }
    /** Alias permission canonical trùng dừng danh mục, không trả tập quyền có hai ID cho cùng mã. */
    @Test void duplicateCanonicalPermissionCatalogFailsWithoutDeletingRows(){
        makeAdmin(caller);var a=new Permission();a.setPermissionName("EDIT_ISSUE");emPermission(a);
        var b=new Permission();b.setPermissionName(" edit_issue ");emPermission(b);
        assertThatThrownBy(permissionCatalog::getAllPermissions).isInstanceOf(com.example.jira.exception.ConflictException.class);
        assertThat(jdbc.queryForObject("select count(*) from permissions",Integer.class)).isEqualTo(2);
    }

    @Autowired ProjectServiceImpl projectService;
    @Autowired AdminRoleQueryService roleCatalog;
    @Autowired PermissionServiceImpl permissionCatalog;
    @Autowired RolePermissionServiceImpl roleGrants;

    /** Tạo project thường ghi lead/membership cùng transaction; trùng key không tạo thêm dự án hoặc membership. */
    @Test void ordinaryCreatorGetsOwnManagerMembershipAndCanDeleteEmptyProject(){
        var pm=roleRows.saveAndFlush(Fixtures.role(0,"PROJECT_MANAGER"));
        var request=new com.example.jira.dto.project.CreateProjectRequest();request.setProjectName("Owned");request.setProjectKey("OWNED");
        var result=projectService.createProject(request);int id=result.getProjectId();
        assertThat(result.getMemberCount()).isEqualTo(1);
        assertThat(projects.findById(id).orElseThrow().getLead().getUserId()).isEqualTo(caller.getUserId());
        tx(()->{assertThat(members.findByProject_ProjectIdAndUser_UserId(id,caller.getUserId()).orElseThrow().getRole().getRoleId()).isEqualTo(pm.getRoleId());return null;});
        assertThat(roleAssignments.count()).isZero();
        assertThatThrownBy(()->projectService.createProject(request)).isInstanceOf(com.example.jira.exception.ConflictException.class);
        when(security.hasPermission(id,PermissionName.DELETE_PROJECT)).thenReturn(true);
        projectService.deleteProject(id);
        assertThat(projects.existsById(id)).isFalse();assertThat(members.findByProject_ProjectId(id)).isEmpty();
    }
    /** FK từ issue chặn xóa sau dọn sole lead membership; rollback khôi phục đúng membership và project. */
    @Test void ownerMembershipRemovalRollsBackWhenProjectHasIssue(){
        roleRows.saveAndFlush(Fixtures.role(0,"PROJECT_MANAGER"));
        var request=new com.example.jira.dto.project.CreateProjectRequest();request.setProjectName("Blocked");request.setProjectKey("BLOCKED");
        int id=projectService.createProject(request).getProjectId();
        var issue=new Issue();issue.setProject(projects.findById(id).orElseThrow());issue.setSummary("Keep");issue.setIssueKey("BLOCKED-1");issue.setIssueNumber(1);issues.saveAndFlush(issue);
        when(security.hasPermission(id,PermissionName.DELETE_PROJECT)).thenReturn(true);
        assertThatThrownBy(()->projectService.deleteProject(id)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(projects.existsById(id)).isTrue();assertThat(members.findByProject_ProjectId(id)).hasSize(1);assertThat(issues.count()).isEqualTo(1);
    }
    /** Role default thiếu thì không lưu project mồ côi; audit lỗi bên ngoài transaction cũng rollback cả membership. */
    @Test void projectCreateRollbackAndMissingDefaultAreAtomic(){
        var request=new com.example.jira.dto.project.CreateProjectRequest();request.setProjectName("Atomic");request.setProjectKey("ATOMIC");
        assertThatThrownBy(()->projectService.createProject(request)).isInstanceOf(com.example.jira.exception.ConflictException.class);
        assertThat(projects.count()).isEqualTo(1);assertThat(members.count()).isZero();
        roleRows.saveAndFlush(Fixtures.role(0,"PROJECT_MANAGER"));
        assertThatThrownBy(()->tx(()->{projectService.createProject(request);throw new IllegalStateException("rollback audit");})).hasMessageContaining("rollback audit");
        assertThat(projects.count()).isEqualTo(1);assertThat(members.count()).isZero();
    }
    /** Hai lượt cùng key trên hai transaction chỉ tạo đúng một project và một membership. */
    @Test void concurrentProjectCreationCannotDuplicateMembership() throws Exception {
        roleRows.saveAndFlush(Fixtures.role(0,"PROJECT_MANAGER"));
        var request=new com.example.jira.dto.project.CreateProjectRequest();request.setProjectName("Race");request.setProjectKey("RACE");
        var results=race(()->{Fixtures.login(caller.getUserId());return outcome(()->projectService.createProject(request));});
        assertThat(results.stream().filter(r->r.failure()==null).count()).isEqualTo(1);
        assertThat(results.stream().filter(r->r.failure() instanceof com.example.jira.exception.ConflictException).count()).isEqualTo(1);
        assertThat(projects.count()).isEqualTo(2);assertThat(members.count()).isEqualTo(1);
    }
    /** CRUD custom giữ ID/grants khi đổi tên; xóa role rỗng dọn riêng grants và lưu audit ROLE. */
    @Test void roleCrudNormalizesPreservesLinksAndCleansOnlyOwnGrants() throws Exception {
        makeAdmin(caller);
        String sql=java.nio.file.Files.readString(java.nio.file.Path.of("scripts/migrations/010_role_permission_audit.sql"));jdbc.execute(sql);jdbc.execute(sql);
        var request=new com.example.jira.dto.user_role.UserRoleRequest();request.setRoleName(" reviewer ");
        int id=roleService.createRole(request).getRole();
        assertThat(roleRows.findById(id).orElseThrow().getRoleName()).isEqualTo("REVIEWER");
        assertThatThrownBy(()->roleService.createRole(request)).isInstanceOf(com.example.jira.exception.ConflictException.class);
        var permission=new Permission();permission.setPermissionName("EDIT_ISSUE");permission=emPermission(permission);
        roleGrants.addPermissionToRole(id,permission.getPermissionId());
        request.setRoleName("REVIEWER_TWO");roleService.updateRole(id,request);
        assertThat(permissionLinks.existsByRole_RoleIdAndPermission_PermissionId(id,permission.getPermissionId())).isTrue();
        var count=roleCatalog.list().stream().filter(r->r.role()==id).findFirst().orElseThrow();assertThat(count.scope()).isEqualTo("PROJECT");assertThat(count.globalAssignmentCount()).isZero();
        roleService.deleteRole(id);
        assertThat(roleRows.existsById(id)).isFalse();assertThat(permissionLinks.count()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where entity_type='ROLE' and entity_id=?",Integer.class,id)).isEqualTo(4);
    }
    /** Role project không được gán global; catalog cố định không được phá qua API legacy, grant global-only bị chặn. */
    @Test void scopeAndFixedPermissionGuardsProtectLegacyApis(){
        makeAdmin(caller);var developer=roleRows.saveAndFlush(Fixtures.role(0,"DEVELOPER"));
        assertThatThrownBy(()->accounts.grantRole(caller.getUserId(),developer.getRoleId())).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        var req=new com.example.jira.dto.permission.PermissionRequest();req.setPermissionName("DELETE_PROJECT");var saved=permissionCatalog.createPermission(req);
        assertThatThrownBy(()->permissionCatalog.deletePermission(saved.getPermissionId())).isInstanceOf(com.example.jira.exception.ConflictException.class);
        assertThatThrownBy(()->roleGrants.addPermissionToRole(developer.getRoleId(),saved.getPermissionId())).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        req.setPermissionName("MADE_UP");assertThatThrownBy(()->permissionCatalog.createPermission(req)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThat(roleAssignments.count()).isEqualTo(1);
    }
    /** Giúp tạo permission thật trên DB test trong transaction, không gọi API catalog đã được test ở case riêng. */
    private Permission emPermission(Permission p){return tx(()->{em.persist(p);em.flush();return p;});}

    private <T> T tx(Supplier<T> action) { return new TransactionTemplate(manager).execute(status -> action.get()); }
    // Giới hạn thời gian để deadlock/barrier hỏng làm test thất bại thay vì treo vô hạn.
    private static void await(CyclicBarrier barrier) {
        try { barrier.await(10, TimeUnit.SECONDS); } catch (Exception e) { throw new IllegalStateException("Concurrent test synchronization failed", e); }
    }
    private <T> List<T> race(Supplier<T> action) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try { var a = pool.submit(action::get); var b = pool.submit(action::get); return List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS)); }
        finally { pool.shutdownNow(); assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue(); }
    }
    // Thu kết quả từng request để tách lỗi nghiệp vụ dự kiến khỏi lỗi hạ tầng bất ngờ.
    private Outcome outcome(Supplier<?> action) {
        try { return new Outcome(action.get(), null); } catch (RuntimeException ex) { return new Outcome(null, ex); }
    }
    private record Outcome(Object value, RuntimeException failure) { }
    // Chèn khoảng dừng sau truy vấn thật để code hiện tại cùng đọc dữ liệu cũ trước khi ghi.
    // Chỉ thay dependency của bean test, giữ nguyên service và truy vấn PostgreSQL thật.
    // Chờ có giới hạn: nếu bản sửa dùng khóa DB để tuần tự hóa, lượt đầu vẫn được chạy tiếp.
    private <T> T withPausedReads(Object service, String field, Object repository, Class<?> repositoryType,
                                  String method, CheckedSupplier<T> action) throws Exception {
        var readers = new CountDownLatch(2); var factory = new ProxyFactory();
        factory.setInterfaces(repositoryType); factory.setTarget(repository);
        factory.addAdvice((MethodInterceptor) invocation -> {
            Object result = invocation.proceed();
            if (invocation.getMethod().getName().equals(method)) {
                readers.countDown(); readers.await(3, TimeUnit.SECONDS);
            }
            return result;
        });
        Object target = AopTestUtils.getUltimateTargetObject(service);
        ReflectionTestUtils.setField(target, field, factory.getProxy());
        try { return action.get(); } finally { ReflectionTestUtils.setField(target, field, repository); }
    }
    @FunctionalInterface private interface CheckedSupplier<T> { T get() throws Exception; }
}
