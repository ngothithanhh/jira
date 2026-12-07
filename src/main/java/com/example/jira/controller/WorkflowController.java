package com.example.jira.controller;

import com.example.jira.dto.issue.issue_status.IssueStatusResponse;
import com.example.jira.dto.workflow.WorkflowRuleRequest;
import com.example.jira.dto.workflow.WorkflowRuleResponse;
import com.example.jira.service.WorkflowRuleService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/workflows")
@RequiredArgsConstructor
public class WorkflowController {

    private final WorkflowRuleService workflowRuleService;
    private final com.example.jira.service.impl.ProjectWorkflowService projectWorkflow;

    @GetMapping("/rules")
    public ResponseEntity<List<WorkflowRuleResponse>> getAllRules() {
        return ResponseEntity.ok(workflowRuleService.getAllRules());
    }

    @PostMapping("/rules")
    public ResponseEntity<WorkflowRuleResponse> createRule(@RequestBody WorkflowRuleRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(workflowRuleService.createRule(request));
    }

    @DeleteMapping("/rules/{ruleId}")
    public ResponseEntity<Void> deleteRule(@PathVariable int ruleId) {
        workflowRuleService.deleteRule(ruleId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/allowed-transitions")
    public ResponseEntity<List<IssueStatusResponse>> getAllowedNextStatuses(@RequestParam(defaultValue="0") int currentStatusId,@RequestParam(defaultValue="0") int projectId) {
        // Client cũ phải khai project rõ ràng; không trả bộ mẫu như quy tắc đang áp dụng cho mọi project.
        return ResponseEntity.ok(projectWorkflow.allowed(projectId,currentStatusId));
    }
}
