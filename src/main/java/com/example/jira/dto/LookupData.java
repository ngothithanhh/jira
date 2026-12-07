package com.example.jira.dto;

import jakarta.validation.constraints.*;
import lombok.Data;
import java.util.List;

public final class LookupData {
    private LookupData() { }
    @Data
    public static class Request {
        @Size(max=200) private String keyword="";
        @Min(0) @Max(100000) private int page=0;
        @Min(1) @Max(50) private int size=20;
        @Positive private Integer selectedId;
        @Pattern(regexp="ALL|OPEN|STARTED|FUTURE") private String state="ALL";
    }
    public record Option(int id,String label,String description,String state) { }
    public record Page(List<Option> items,int page,int size,long totalItems,int totalPages,Option selected) { }
}
