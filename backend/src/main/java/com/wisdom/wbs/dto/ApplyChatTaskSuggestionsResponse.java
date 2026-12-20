package com.wisdom.wbs.dto;

import java.util.List;

public record ApplyChatTaskSuggestionsResponse(
        List<ItemResult> results,
        int createdCount,
        int skippedDuplicateCount,
        int failedCount
) {
    public record ItemResult(
            String suggestionKey,
            String title,
            String status,
            String message,
            WorkspaceTaskDTO task
    ) {}
}
