package com.example.jira.controller;

import com.example.jira.dto.LookupData;
import com.example.jira.service.impl.LookupService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api")
public class LookupController {
    private final LookupService service;
    /** Chỉ đọc project người gọi được thấy; request chỉ mang từ khóa/phân trang/ID chọn, không nhận actor hoặc quyền. */
    @GetMapping("/lookups/projects")
    public LookupData.Page projects(@Valid @ModelAttribute LookupData.Request request) { return service.projects(request); }
    /** ID project trên URL giới hạn mọi members/boards/sprints được trả về; service kiểm VIEW_PROJECT trước query. */
    @GetMapping("/projects/{projectId}/lookups/{kind:members|boards|sprints}")
    public LookupData.Page scoped(@PathVariable int projectId,@PathVariable String kind,@Valid @ModelAttribute LookupData.Request request) { return service.scoped(projectId,kind,request); }
}
