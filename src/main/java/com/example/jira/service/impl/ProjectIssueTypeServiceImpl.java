package com.example.jira.service.impl;

import com.example.jira.dto.issue.issue_type.ProjectIssueTypeResponse;
import com.example.jira.enums.PermissionName;
import com.example.jira.repository.IssueTypeRepository;
import com.example.jira.security.ProjectSecurity;
import com.example.jira.service.ProjectIssueTypeService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

@Service @RequiredArgsConstructor
public class ProjectIssueTypeServiceImpl implements ProjectIssueTypeService {
    private final ProjectSecurity projectSecurity;
    private final IssueTypeRepository issueTypeRepository;

    /**
     * Form tạo issue/bộ lọc gửi projects.project_id từ URL; kiểm quyền xem trước khi đọc danh mục chung.
     * Không đọc/ghi project_issue_types. Trả projectId để client kiểm đúng dự án, chỉ Task là mặc định.
     */
    @Override @Transactional(readOnly=true)
    public List<ProjectIssueTypeResponse> getProjectIssueTypes(int projectId) {
        projectSecurity.requirePermission(projectId, PermissionName.VIEW_PROJECT);
        return issueTypeRepository.findAll(Sort.by("issueTypeId")).stream().map(type ->
            ProjectIssueTypeResponse.builder().projectId(projectId).issueTypeId(type.getIssueTypeId())
                .issueTypeName(type.getTypeName()).isDefault("Task".equalsIgnoreCase(type.getTypeName().trim())).build()
        ).toList();
    }

    /** API gán cũ đã ngừng: kiểm quyền project rồi trả410, không tạo hay sửa liên kết. */
    @Override public void assignIssueType(int projectId, int issueTypeId, boolean isDefault) { retired(projectId); }

    /** Mọi project mặc định Task; API đổi mặc định cũ trả410 và giữ nguyên dữ liệu legacy. */
    @Override public void setDefaultIssueType(int projectId, int issueTypeId) { retired(projectId); }

    /** Danh mục chung không còn bước gỡ; không xóa liên kết hoặc đổi loại issue qua API cũ. */
    @Override public void removeIssueType(int projectId, int issueTypeId) { retired(projectId); }

    /** Chặn người không có quyền trước khi báo API đã ngừng; không khóa/ghi DB vì không còn mutation. */
    private void retired(int projectId) {
        projectSecurity.requireIssueTypeManagement(projectId);
        throw new ResponseStatusException(HttpStatus.GONE, "Dự án dùng danh mục chung và mặc định Task; cấu hình gán/gỡ đã ngừng.");
    }
}
