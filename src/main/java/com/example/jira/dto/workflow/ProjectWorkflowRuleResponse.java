package com.example.jira.dto.workflow;
import com.example.jira.dto.issue.issue_status.IssueStatusResponse;

public record ProjectWorkflowRuleResponse(int ruleId,int projectId,IssueStatusResponse fromStatus,IssueStatusResponse toStatus) {}
