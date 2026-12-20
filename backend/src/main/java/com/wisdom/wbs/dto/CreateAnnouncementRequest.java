package com.wisdom.wbs.dto;

import lombok.Data;

import java.util.List;
import java.util.UUID;

@Data
public class CreateAnnouncementRequest {
    private String title;
    private String detail;
    /** ALL or USER */
    private String target;
    /** NORMAL or IMPORTANT */
    private String priority;
    private List<UUID> recipientIds;
}
