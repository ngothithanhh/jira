package com.example.jira.regression;
import com.example.jira.entity.*;
import com.example.jira.enums.*;
import com.example.jira.repository.*;
import com.example.jira.security.*;
import com.example.jira.service.impl.*;
import com.example.jira.config.DatabaseSeeder;
import com.example.jira.dto.workflow.WorkflowRuleRequest;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.test.context.*;
import org.springframework.transaction.*;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import static org.assertj.core.api.Assertions.*;

/** Quyền thật và transaction trên cluster PG riêng; không dùng dữ liệu ứng dụng. */
@DataJpaTest(properties={"spring.jpa.hibernate.ddl-auto=create-drop","spring.jpa.show-sql=false"},showSql=false)
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes=ProjectWorkflowIT.Config.class)
@Transactional(propagation=Propagation.NOT_SUPPORTED)
class ProjectWorkflowIT {
 @DynamicPropertySource static void database(DynamicPropertyRegistry r){PostgresRegressionIT.database(r);}
 @TestConfiguration @org.springframework.boot.autoconfigure.domain.EntityScan("com.example.jira.entity")
 @org.springframework.data.jpa.repository.config.EnableJpaRepositories("com.example.jira.repository")
 @Import({ProjectWorkflowService.class,ProjectSecurity.class,GlobalSecurity.class,AuditLogServiceImpl.class,DatabaseSeeder.class})
 static class Config {@Bean org.springframework.security.crypto.password.PasswordEncoder encoder(){return new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4);}}
 @Autowired JdbcTemplate jdbc; @Autowired PlatformTransactionManager transactions;
 @Autowired ProjectWorkflowService service; @Autowired ProjectWorkflowRuleRepository rules; @Autowired WorkflowRuleRepository templates;
 @Autowired ProjectRepository projects; @Autowired UserRepository users; @Autowired UserRoleRepository roles; @Autowired ProjectMemberRepository members;
 @Autowired PermissionRepository permissions; @Autowired RolePermissionRepository grants; @Autowired IssueStatusRepository statuses; @Autowired DatabaseSeeder seeder;
 User lead,pm,dev;Project a,b;UserRole manager,developer;IssueStatus todo,doing,done;
 @BeforeEach void seed(){
  assertThat(jdbc.queryForObject("select current_database()",String.class)).isEqualTo("jira_regression");
  jdbc.execute("TRUNCATE users,projects,user_roles,permissions,issue_types,issue_statuses,workflow_rules RESTART IDENTITY CASCADE");
  lead=user("lead");pm=user("pm");dev=user("dev");seeder.run();manager=roles.findByRoleName("PROJECT_MANAGER").orElseThrow();developer=roles.findByRoleName("DEVELOPER").orElseThrow();
  a=project("A");b=project("B");member(a,pm,manager);member(a,dev,developer);member(b,dev,developer);
  todo=statuses.saveAndFlush(Fixtures.status(0,"Todo",StatusCategory.TO_DO));doing=statuses.saveAndFlush(Fixtures.status(0,"Doing",StatusCategory.IN_PROGRESS));done=statuses.saveAndFlush(Fixtures.status(0,"Done",StatusCategory.DONE));Fixtures.login(pm.getUserId());
 }
 @AfterEach void clear(){org.springframework.security.core.context.SecurityContextHolder.clearContext();}
 /** PM là member, không phải lead; quyền chỉ có trên A. ID rule của B không thể dùng để xóa qua A. */
 @Test void permissionsAndCrossProjectIds(){
  var edge=service.create(a.getProjectId(),request(todo,done));assertThat(edge.projectId()).isEqualTo(a.getProjectId());
  assertThatThrownBy(()->service.create(b.getProjectId(),request(todo,done))).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  Fixtures.login(dev.getUserId());assertThat(service.list(a.getProjectId())).hasSize(1);
  assertThatThrownBy(()->service.delete(a.getProjectId(),edge.ruleId())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
  Fixtures.login(lead.getUserId());var foreign=service.create(b.getProjectId(),request(todo,doing));
  Fixtures.login(pm.getUserId());assertThatThrownBy(()->service.delete(a.getProjectId(),foreign.ruleId())).isInstanceOf(com.example.jira.exception.NotFoundException.class);
  assertThat(rules.count()).isEqualTo(2);
 }
 /** A/B dùng cùng status nhưng cạnh độc lập; xóa hết A không đọc lại mẫu và không đổi B. */
 @Test void emptyRulesDoNotFallback(){
  var template=new WorkflowRule();template.setFromStatus(todo);template.setToStatus(done);templates.saveAndFlush(template);
  Fixtures.login(lead.getUserId());var first=service.create(a.getProjectId(),request(todo,done));service.create(b.getProjectId(),request(todo,done));
  service.delete(a.getProjectId(),first.ruleId());assertThat(service.allowed(a.getProjectId(),todo.getStatusId())).isEmpty();assertThat(service.allowed(b.getProjectId(),todo.getStatusId())).hasSize(1);
  assertThat(templates.count()).isEqualTo(1);assertThat(jdbc.queryForObject("select count(*) from audit_logs where project_id=?",Integer.class,a.getProjectId())).isEqualTo(2);
 }
 /** Dữ liệu sai không ghi cạnh/audit; DELETE lặp trả404, không báo thành công giả. */
 @Test void invalidEdgesAndRepeatedDelete(){
  assertThatThrownBy(()->service.create(a.getProjectId(),request(todo,todo))).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
  assertThatThrownBy(()->service.create(a.getProjectId(),new WorkflowRuleRequest(todo.getStatusId(),99999))).isInstanceOf(com.example.jira.exception.NotFoundException.class);
  assertThat(rules.count()).isZero();var edge=service.create(a.getProjectId(),request(todo,doing));service.delete(a.getProjectId(),edge.ruleId());
  assertThatThrownBy(()->service.delete(a.getProjectId(),edge.ruleId())).isInstanceOf(com.example.jira.exception.NotFoundException.class);assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_logs",Integer.class)).isEqualTo(2);
 }
 /** Hai transaction tạo cùng cạnh chỉ một commit; audit không có dòng thành công của lượt bị từ chối. */
 @Test void duplicateCreatesSerialize()throws Exception{
  var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
  try{var jobs=new ArrayList<Future<Boolean>>();for(int n=0;n<2;n++)jobs.add(pool.submit(()->{Fixtures.login(pm.getUserId());start.await();try{service.create(a.getProjectId(),request(todo,done));return true;}catch(com.example.jira.exception.ConflictException e){return false;}finally{clear();}}));start.countDown();
   assertThat(jobs.get(0).get(15,TimeUnit.SECONDS)^jobs.get(1).get(15,TimeUnit.SECONDS)).isTrue();assertThat(rules.count()).isEqualTo(1);assertThat(jdbc.queryForObject("select count(*) from audit_logs",Integer.class)).isEqualTo(1);
  }finally{pool.shutdownNow();}
 }
 /** Đổi membership trong transaction giữ khóa trước; lượt đang chờ phải kiểm role mới rồi dừng trước ghi. */
 @Test void revokedMembershipWhileWaitingStopsWrite()throws Exception{
  var pool=Executors.newSingleThreadExecutor();var started=new CountDownLatch(1);var future=new java.util.concurrent.atomic.AtomicReference<Future<?>>();
  // Latch chỉ phát sau lần kiểm quyền đầu thành công; main giữ khóa project nên worker chắc chắn chờ trước lần kiểm lại.
  var target=org.springframework.test.util.AopTestUtils.getUltimateTargetObject(service);var original=org.springframework.test.util.ReflectionTestUtils.getField(target,"security");
  var factory=new org.springframework.aop.framework.ProxyFactory(original);factory.setProxyTargetClass(true);
  factory.addAdvice((org.aopalliance.intercept.MethodInterceptor)call->{var result=call.proceed();if(call.getMethod().getName().equals("requirePermission"))started.countDown();return result;});
  org.springframework.test.util.ReflectionTestUtils.setField(target,"security",factory.getProxy());
  try{tx(()->{projects.findByIdForUpdate(a.getProjectId()).orElseThrow();future.set(pool.submit(()->{Fixtures.login(pm.getUserId());try{assertThatThrownBy(()->service.create(a.getProjectId(),request(todo,done))).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);}finally{clear();}}));try{assertThat(started.await(5,TimeUnit.SECONDS)).isTrue();}catch(InterruptedException e){throw new RuntimeException(e);}var member=members.findByProject_ProjectIdAndUser_UserId(a.getProjectId(),pm.getUserId()).orElseThrow();member.setRole(developer);members.saveAndFlush(member);return null;});future.get().get(15,TimeUnit.SECONDS);assertThat(rules.count()).isZero();
  }finally{org.springframework.test.util.ReflectionTestUtils.setField(target,"security",original);pool.shutdownNow();}
 }
 /** Restart không phục hồi grant bị thu hồi; migration bên dưới chỉ cấp một lần. */
 @Test void revokedGrantStaysRevokedAfterSeed(){
  var permission=permissions.findByPermissionName("MANAGE_WORKFLOW").orElseThrow();grants.deleteById(new RolePermissionId(manager.getRoleId(),permission.getPermissionId()));seeder.run();
  assertThatThrownBy(()->service.create(a.getProjectId(),request(todo,done))).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
 }
 /** Chạy SQL migration thật từ schema cũ; so tập cạnh chứ không chỉ số lượng, project tạo sau dùng copyTemplate. */
 @Test void migrationCopiesAndNewProjectSnapshot()throws Exception{
  var template=new WorkflowRule();template.setFromStatus(todo);template.setToStatus(done);templates.saveAndFlush(template);
  tx(()->{jdbc.execute("DROP TABLE project_workflow_rules");try{var script=java.nio.file.Files.readString(java.nio.file.Path.of("scripts/migrations/017_project_workflows.sql"));jdbc.execute(script);}catch(java.io.IOException e){throw new RuntimeException(e);}return null;});
  assertThat(jdbc.queryForObject("SELECT count(*) FROM permissions WHERE permission_name='MANAGE_WORKFLOW'",Integer.class)).isEqualTo(1);
  assertThat(service.allowed(a.getProjectId(),todo.getStatusId())).extracting(s->s.getStatusId()).containsExactly(done.getStatusId());Fixtures.login(lead.getUserId());assertThat(service.list(b.getProjectId())).hasSize(1);
  var c=project("C");tx(()->{rules.copyTemplate(c.getProjectId());return null;});templates.deleteAll();assertThat(service.list(c.getProjectId())).hasSize(1);assertThat(service.list(a.getProjectId())).hasSize(1);
 }
 /** Audit thất bại phải rollback cạnh vừa insert. Trigger chỉ tồn tại trong case này rồi được gỡ. */
 @Test void auditFailureRollsBack(){
  jdbc.execute("CREATE FUNCTION reject_workflow_audit() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'test audit failure'; END $$");jdbc.execute("CREATE TRIGGER workflow_audit_failure BEFORE INSERT ON audit_logs FOR EACH ROW EXECUTE FUNCTION reject_workflow_audit()");
  try{assertThatThrownBy(()->service.create(a.getProjectId(),request(todo,done))).isInstanceOf(RuntimeException.class);assertThat(rules.count()).isZero();}finally{jdbc.execute("DROP TRIGGER workflow_audit_failure ON audit_logs");jdbc.execute("DROP FUNCTION reject_workflow_audit()");}
 }
 /** Chỉ tạo fixture đã commit để các thread nhìn thấy cùng project/membership. */
 User user(String name){var u=Fixtures.user(0);u.setEmail(name+"@wf.test.invalid");u.setUserName(name);u.setEnabled(true);return users.saveAndFlush(u);}
 Project project(String key){var p=Fixtures.project(0);p.setProjectKey(key);p.setLead(lead);return projects.saveAndFlush(p);}
 void member(Project p,User u,UserRole r){var m=new ProjectMember();m.setId(new ProjectMemberId(p.getProjectId(),u.getUserId()));m.setProject(p);m.setUser(u);m.setRole(r);members.saveAndFlush(m);}
 WorkflowRuleRequest request(IssueStatus from,IssueStatus to){return new WorkflowRuleRequest(from.getStatusId(),to.getStatusId());}
 <T>T tx(Supplier<T> work){return new TransactionTemplate(transactions).execute(s->work.get());}
}
