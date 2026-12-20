package com.wisdom.wbs.dto;

import java.util.List;

public record ApplyChatTaskSuggestionsRequest(
        String requestId,
        Boolean autoAssign,
        List<TaskItem> items
) {
    public record TaskItem(
            String suggestionKey,
            String title,
            String description,
            String assigneeId,
            String due,
            List<String> sourceIds
    ) {}
}
