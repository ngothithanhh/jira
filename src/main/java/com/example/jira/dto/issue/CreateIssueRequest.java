package com.example.jira.dto.issue;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateIssueRequest {
    private int projectId;
    private int issueTypeId;
    private String summary;
    private String description;
    private String priority;
    
    private Integer parentIssueId;
    // ID users và sprints tùy chọn; null giữ cách tạo issue chưa phân công trong product backlog.
    private Integer assigneeId;
    private Integer sprintId;
}
