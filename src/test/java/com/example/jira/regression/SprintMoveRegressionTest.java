package com.example.jira.regression;

import com.example.jira.entity.*;
import com.example.jira.enums.*;
import com.example.jira.repository.*;
import com.example.jira.security.ProjectSecurity;
import com.example.jira.service.AuditLogService;
import com.example.jira.service.impl.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

@ExtendWith(MockitoExtension.class)
class SprintMoveRegressionTest {
    @Mock AuditLogService audit; @Mock SprintRepository sprints; @Mock ProjectRepository projects;
    @Mock IssueRepository issues; @Mock SprintIssueRepository links; @Mock ProjectSecurity security;
    @Mock EntityManager em; @Mock SprintMetricsService metrics;
    @InjectMocks SprintServiceImpl service;
    @BeforeEach void fixture() {
        lenient().when(projects.findById(10)).thenReturn(Optional.of(Fixtures.project(10)));
        lenient().when(projects.findByIdForUpdate(10)).thenReturn(Optional.of(Fixtures.project(10)));
        lenient().when(security.hasPermission(10,PermissionName.MANAGE_SPRINT)).thenReturn(true);
        lenient().when(issues.findById(5)).thenReturn(Optional.of(Fixtures.issue(5,10)));
    }
    @Test void staleSourceNeverDeletesOrCaptures() {
        var active=Fixtures.sprint(100,10,SprintState.ACTIVE);
        var link=new SprintIssue();link.setSprint(active);link.setIssue(Fixtures.issue(5,10));
        when(sprints.findById(101)).thenReturn(Optional.of(Fixtures.sprint(101,10,SprintState.FUTURE)));
        when(links.findByIssue_IssueIdAndSprint_StateIn(eq(5),anyCollection())).thenReturn(List.of(link));
        assertThatThrownBy(()->service.moveIssue(10,5,null,101)).hasMessageContaining("đã chuyển");
        verify(links,never()).delete(any());verify(links,never()).save(any());verifyNoInteractions(audit,metrics);
    }
    @Test void foreignDestinationNeverDeletesSource() {
        when(sprints.findById(100)).thenReturn(Optional.of(Fixtures.sprint(100,10,SprintState.ACTIVE)));
        when(sprints.findById(101)).thenReturn(Optional.of(Fixtures.sprint(101,20,SprintState.FUTURE)));
        assertThatThrownBy(()->service.moveIssue(10,5,100,101)).hasMessageContaining("thuộc dự án");
        verifyNoInteractions(links,audit,metrics);
    }
    @Test void permissionDeniedBeforeProjectLockOrMembership() {
        when(security.hasPermission(10,PermissionName.MANAGE_SPRINT)).thenReturn(false);
        assertThatThrownBy(()->service.moveIssue(10,5,null,100)).hasMessageContaining("quyền");
        verify(projects,never()).findByIdForUpdate(anyInt());verifyNoInteractions(links,audit,metrics);
    }
    @Test void closedDestinationNeverDeletesSource() {
        when(sprints.findById(100)).thenReturn(Optional.of(Fixtures.sprint(100,10,SprintState.ACTIVE)));
        when(sprints.findById(101)).thenReturn(Optional.of(Fixtures.sprint(101,10,SprintState.CLOSED)));
        assertThatThrownBy(()->service.moveIssue(10,5,100,101)).hasMessageContaining("đã đóng");
        verifyNoInteractions(links,audit,metrics);
    }
}
