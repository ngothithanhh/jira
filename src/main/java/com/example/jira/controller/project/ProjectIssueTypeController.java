package com.example.jira.controller.project;

import com.example.jira.dto.issue.issue_type.ProjectIssueTypeResponse;
import com.example.jira.service.ProjectIssueTypeService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/projects/{projectId}/issue-types")
@RequiredArgsConstructor
public class ProjectIssueTypeController {

    private final ProjectIssueTypeService projectIssueTypeService;

    @GetMapping
    public ResponseEntity<List<ProjectIssueTypeResponse>> getIssueTypesForProject(@PathVariable int projectId) {
        return ResponseEntity.ok(projectIssueTypeService.getProjectIssueTypes(projectId));
    }

    /** Tương thích URL cũ: service kiểm quyền rồi trả410, không còn ghi liên kết project/type. */
    @io.swagger.v3.oas.annotations.Operation(deprecated=true,summary="Đã ngừng gán loại vào dự án (410)")
    @PostMapping("/{issueTypeId}")
//    @PreAuthorize("hasPermission(#projectId, 'PROJECT_ADMIN')")
    public ResponseEntity<Void> assignIssueTypeToProject(
            @PathVariable int projectId,
            @PathVariable int issueTypeId,
            @RequestParam(defaultValue = "false") boolean isDefault) {

        projectIssueTypeService.assignIssueType(projectId, issueTypeId, isDefault);
        return ResponseEntity.ok().build();
    }

    /** Task là mặc định chung; giữ route để client cũ nhận lỗi410 rõ ràng. */
    @io.swagger.v3.oas.annotations.Operation(deprecated=true,summary="Đã ngừng đổi loại mặc định theo dự án (410)")
    @PutMapping("/{issueTypeId}/default")
//    @PreAuthorize("hasPermission(#projectId, 'PROJECT_ADMIN')")
    public ResponseEntity<Void> setDefaultIssueType(
            @PathVariable int projectId,
            @PathVariable int issueTypeId) {

        projectIssueTypeService.setDefaultIssueType(projectId, issueTypeId);
        return ResponseEntity.ok().build();
    }

    /** Không còn gỡ loại theo project; service trả410 sau kiểm quyền. */
    @io.swagger.v3.oas.annotations.Operation(deprecated=true,summary="Đã ngừng gỡ loại khỏi dự án (410)")
    @DeleteMapping("/{issueTypeId}")
//    @PreAuthorize("hasPermission(#projectId, 'PROJECT_ADMIN')")
    public ResponseEntity<Void> removeIssueTypeFromProject(
            @PathVariable int projectId,
            @PathVariable int issueTypeId) {

        projectIssueTypeService.removeIssueType(projectId, issueTypeId);
        return ResponseEntity.noContent().build();
    }
}

