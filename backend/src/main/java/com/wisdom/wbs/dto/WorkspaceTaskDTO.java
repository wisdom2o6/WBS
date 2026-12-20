package com.wisdom.wbs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkspaceTaskDTO {
    private String id;
    private String workspaceId;
    private String projectId;
    private String project;
    private String title;
    private String description;
    private String assigneeId;
    private String assigneeName;
    private String createdById;
    private String createdByName;
    private String due;
    private String priority;
    private boolean done;
    private String status;
    private String completionNote;
    private String completedAt;
    private String createdAt;
}
