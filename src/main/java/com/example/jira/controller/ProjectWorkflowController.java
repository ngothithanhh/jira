package com.example.jira.controller;
import com.example.jira.service.impl.ProjectWorkflowService;
import com.example.jira.dto.workflow.*;
import com.example.jira.dto.issue.issue_status.IssueStatusResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import java.util.List;

@RestController @RequestMapping("/api/projects/{projectId}/workflows") @RequiredArgsConstructor
public class ProjectWorkflowController {
    private final ProjectWorkflowService service;
    /** Project từ path, actor từ JWT; service kiểm VIEW_PROJECT trước đọc. */
    @GetMapping("/rules") public List<ProjectWorkflowRuleResponse> list(@PathVariable int projectId){return service.list(projectId);}
    /** Chỉ nhận hai status ID; project/actor không nhận từ body. */
    @PostMapping("/rules") public ResponseEntity<ProjectWorkflowRuleResponse> create(@PathVariable int projectId,@RequestBody WorkflowRuleRequest request){return ResponseEntity.status(HttpStatus.CREATED).body(service.create(projectId,request));}
    /** Xóa đúng cặp project/rule; service kiểm quyền và khóa trước ghi. */
    @DeleteMapping("/rules/{ruleId}") public ResponseEntity<Void> delete(@PathVariable int projectId,@PathVariable int ruleId){service.delete(projectId,ruleId);return ResponseEntity.noContent().build();}
    /** Danh sách đích chỉ áp dụng cho project trên path, không dùng bộ mẫu. */
    @GetMapping("/allowed-transitions") public List<IssueStatusResponse> allowed(@PathVariable int projectId,@RequestParam(defaultValue="0") int currentStatusId){return service.allowed(projectId,currentStatusId);}
}
