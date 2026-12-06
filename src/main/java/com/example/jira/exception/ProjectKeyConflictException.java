package com.example.jira.exception;

public class ProjectKeyConflictException extends ConflictException {
    public ProjectKeyConflictException() {
        super("Khóa dự án đã tồn tại!");
    }
}
