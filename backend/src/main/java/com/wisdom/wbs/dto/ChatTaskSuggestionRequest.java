package com.wisdom.wbs.dto;

import java.util.List;

/** Client-decrypted chat messages sent to Gemini to suggest actionable WBS tasks. */
public record ChatTaskSuggestionRequest(
        Integer limit,
        Boolean consent,
        List<ChatSummaryRequest.MessageInput> messages
) {}
