package com.wisdom.wbs.dto;

import lombok.Data;

import java.util.UUID;

@Data
public class CreateTaskRequest {
    private String title;
    private String description;
    private UUID projectId;
    private String project;
    private UUID assigneeId;
    private String due;
    /** NORMAL or IMPORTANT */
    private String priority;
}
