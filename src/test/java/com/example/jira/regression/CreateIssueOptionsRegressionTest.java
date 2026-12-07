package com.example.jira.regression;

import com.example.jira.dto.issue.CreateIssueRequest;
import com.example.jira.entity.*;
import com.example.jira.enums.*;
import com.example.jira.repository.*;
import com.example.jira.security.ProjectSecurity;
import com.example.jira.service.*;
import com.example.jira.service.impl.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@ExtendWith(MockitoExtension.class)
class CreateIssueOptionsRegressionTest {
 @Mock ProjectSecurity security; @Mock ProjectRepository projects; @Mock IssueTypeRepository types;
 @Mock IssueRepository issues; @Mock UserRepository users; @Mock IssueStatusRepository statuses;
 @Mock ProjectMemberRepository members; @Mock IssueTransitionRepository transitions; @Mock NotificationService notifications;
 @Mock ProjectWorkflowRuleRepository workflow; @Mock jakarta.persistence.EntityManager em; @Mock BoardWipPolicy wip;
 @Mock SprintMetricsService metrics; @Mock SprintRepository sprints; @Mock SprintService sprintService; @Mock AuditLogService audit;
 @InjectMocks IssueServiceImpl service;
 @BeforeEach void login(){Fixtures.login(1);}
 @AfterEach void clear(){org.springframework.security.core.context.SecurityContextHolder.clearContext();}
 private CreateIssueRequest request(){var r=new CreateIssueRequest();r.setProjectId(10);r.setIssueTypeId(7);r.setSummary("Create atomically");r.setPriority("MEDIUM");return r;}
 private void project(){when(security.hasPermission(10,PermissionName.CREATE_ISSUE)).thenReturn(true);when(projects.findByIdForUpdate(10)).thenReturn(Optional.of(Fixtures.project(10)));}
 private void details(){var type=new IssueType();type.setIssueTypeId(7);type.setTypeName("Task");when(types.findById(7)).thenReturn(Optional.of(type));when(users.findById(1)).thenReturn(Optional.of(Fixtures.user(1)));when(statuses.findAll(any(org.springframework.data.domain.Sort.class))).thenReturn(List.of(Fixtures.status(1,"To do",StatusCategory.TO_DO)));when(issues.save(any())).thenAnswer(i->{Issue row=i.getArgument(0);row.setIssueId(55);return row;});}
 private void assignee(){when(members.findByProject_ProjectIdAndUser_UserId(10,2)).thenReturn(Optional.of(new ProjectMember()));when(users.findByIdForUpdate(2)).thenReturn(Optional.of(Fixtures.user(2)));}
 private void sprint(SprintState state,int projectId){var row=new Sprint();row.setSprintId(9);row.setProject(Fixtures.project(projectId));row.setState(state);when(sprints.findById(9)).thenReturn(Optional.of(row));}
 @Test void optionalIdsMustBePositive(){for(int id:new int[]{0,-1}){var r=request();r.setAssigneeId(id);assertThatThrownBy(()->service.createIssue(r)).hasMessageContaining("không hợp lệ");r.setAssigneeId(null);r.setSprintId(id);assertThatThrownBy(()->service.createIssue(r)).hasMessageContaining("không hợp lệ");}verifyNoInteractions(projects,issues);}
 @Test void unassignedBacklogKeepsOldBehavior(){project();details();var result=service.createIssue(request());assertThat(result.getAssigneeId()).isNull();verifyNoInteractions(sprintService,notifications);}
 @Test void assignmentAndSprintAreSavedInSingleCall(){project();details();assignee();sprint(SprintState.ACTIVE,10);var r=request();r.setAssigneeId(2);r.setSprintId(9);var result=service.createIssue(r);assertThat(result.getAssigneeId()).isEqualTo(2);verify(sprintService).addIssueToSprint(9,55);verify(notifications).sendNotification(eq(2),eq(55),eq(1),eq(NotificationType.ISSUE_ASSIGNED),anyString());verify(security,times(2)).requirePermission(10,PermissionName.EDIT_ISSUE);verify(security,times(2)).requirePermission(10,PermissionName.MANAGE_SPRINT);}
 @Test void missingAssignmentPermissionStopsBeforeProjectLock(){when(security.hasPermission(10,PermissionName.CREATE_ISSUE)).thenReturn(true);doThrow(new org.springframework.security.access.AccessDeniedException("assign denied")).when(security).requirePermission(10,PermissionName.EDIT_ISSUE);var r=request();r.setAssigneeId(2);assertThatThrownBy(()->service.createIssue(r)).hasMessageContaining("assign denied");verifyNoInteractions(projects,issues,users);}
 @Test void revokedWhileWaitingStopsBeforeAnyIssueWrite(){project();doThrow(new org.springframework.security.access.AccessDeniedException("revoked")).when(security).requirePermissionAfterProjectLock(any(),eq(PermissionName.CREATE_ISSUE),eq(em));assertThatThrownBy(()->service.createIssue(request())).hasMessageContaining("revoked");verifyNoInteractions(issues,types,sprintService);}
 @Test void nonMemberCannotReceiveNewIssue(){project();var r=request();r.setAssigneeId(2);assertThatThrownBy(()->service.createIssue(r)).hasMessageContaining("không còn thuộc");verifyNoInteractions(issues,notifications,sprintService);}
 @Test void disabledRecipientIsRejectedBeforeSaving(){project();assignee();var disabled=Fixtures.user(2);disabled.setEnabled(false);when(users.findByIdForUpdate(2)).thenReturn(Optional.of(disabled));var r=request();r.setAssigneeId(2);assertThatThrownBy(()->service.createIssue(r)).hasMessageContaining("bị khóa");verifyNoInteractions(issues,notifications,sprintService);}
 @Test void closedSprintIsRejectedBeforeSaving(){project();sprint(SprintState.CLOSED,10);var r=request();r.setSprintId(9);assertThatThrownBy(()->service.createIssue(r)).hasMessageContaining("đóng");verifyNoInteractions(issues,notifications,sprintService);}
 @Test void foreignSprintIsRejectedBeforeSaving(){project();sprint(SprintState.FUTURE,20);var r=request();r.setSprintId(9);assertThatThrownBy(()->service.createIssue(r)).hasMessageContaining("cùng dự án");verifyNoInteractions(issues,notifications,sprintService);}
}
