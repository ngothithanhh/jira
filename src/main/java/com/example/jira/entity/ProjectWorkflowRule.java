package com.example.jira.entity;

import jakarta.persistence.*;
import lombok.*;

/** Cạnh workflow thuộc đúng một project; mẫu toàn hệ thống được lưu riêng trong workflow_rules. */
@Entity @Table(name="project_workflow_rules",uniqueConstraints=@UniqueConstraint(name="uq_project_workflow_edge",columnNames={"project_id","from_status_id","to_status_id"}))
@Getter @Setter @NoArgsConstructor
public class ProjectWorkflowRule {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private int ruleId;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="project_id",nullable=false)
    @org.hibernate.annotations.OnDelete(action=org.hibernate.annotations.OnDeleteAction.CASCADE) private Project project;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="from_status_id",nullable=false) private IssueStatus fromStatus;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="to_status_id",nullable=false) private IssueStatus toStatus;
}
