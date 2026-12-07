package com.example.jira.dto.sprint;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Positive;

/** Hai khóa thuộc sprints; null là backlog. Bắt buộc có cả hai field để thiếu dữ liệu không bị hiểu là gỡ việc. */
public record MoveSprintIssueRequest(
        @JsonProperty(value="sourceSprintId",required=true) @Positive Integer sourceSprintId,
        @JsonProperty(value="targetSprintId",required=true) @Positive Integer targetSprintId) { }
