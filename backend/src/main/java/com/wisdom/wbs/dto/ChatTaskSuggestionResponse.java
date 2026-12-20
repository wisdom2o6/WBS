package com.wisdom.wbs.dto;

import java.util.List;

public record ChatTaskSuggestionResponse(
        List<TaskSuggestion> suggestions,
        int messageCount,
        boolean canAssignOthers,
        List<AssignableMember> assignableMembers
) {
    public record TaskSuggestion(
            String suggestionKey,
            String title,
            String description,
            String assigneeNameHint,
            String assigneeId,
            String due,
            List<ChatSummaryResponse.SourceRef> sources
    ) {}

    public record AssignableMember(
            String id,
            String username,
            String fullName
    ) {}
}
