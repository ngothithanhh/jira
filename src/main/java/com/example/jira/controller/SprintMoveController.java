package com.example.jira.controller;

import com.example.jira.dto.sprint.MoveSprintIssueRequest;
import com.example.jira.service.SprintService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@Validated
public class SprintMoveController {
    private final SprintService service;
    /** projectId/issueId lấy từ route đã xác nhận; actor từ JWT. Service kiểm nguồn hiện tại dưới khóa rồi ghi một lần. */
    @PostMapping("/api/projects/{projectId}/issues/{issueId}/sprint-move")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void move(@PathVariable @Positive int projectId,@PathVariable @Positive int issueId,
                     @Valid @RequestBody MoveSprintIssueRequest request) {
        service.moveIssue(projectId,issueId,request.sourceSprintId(),request.targetSprintId());
    }
}
