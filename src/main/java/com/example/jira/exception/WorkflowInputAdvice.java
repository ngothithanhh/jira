package com.example.jira.exception;
import com.example.jira.controller.ProjectWorkflowController;
import com.example.jira.controller.WorkflowController;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MissingServletRequestParameterException;

/** Chỉ xử lý ID/query sai kiểu của workflow; tránh error dispatch bị security đổi400 thành401. */
@RestControllerAdvice(assignableTypes={ProjectWorkflowController.class,WorkflowController.class})
public class WorkflowInputAdvice {
    /** ID trên path/query phải là số nguyên int; lỗi parse dừng trước service, không đọc hoặc ghi rule. */
    @ExceptionHandler({MethodArgumentTypeMismatchException.class,MissingServletRequestParameterException.class})
    public ResponseEntity<ApiError> invalidId(Exception error){
        return ResponseEntity.badRequest().body(ApiError.of(HttpStatus.BAD_REQUEST,"ID dự án, quy tắc và trạng thái phải là số nguyên hợp lệ"));
    }
}
