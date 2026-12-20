package com.wisdom.wbs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationDTO {
    private String id;
    private String workspaceId;
    private String senderId;
    private String senderName;
    private String type;
    private String priority;
    private String title;
    private String detail;
    private String path;
    private String relatedTaskId;
    private boolean read;
    private String time;
    private String createdAt;
}
