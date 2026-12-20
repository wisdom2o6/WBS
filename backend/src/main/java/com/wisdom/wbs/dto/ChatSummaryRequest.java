package com.wisdom.wbs.dto;

import java.util.List;

/** Client-decrypted chat messages sent only after explicit user confirmation. */
public record ChatSummaryRequest(
        Integer limit,
        Boolean consent,
        List<MessageInput> messages
) {
    public record MessageInput(
            String id,
            String sender,
            String timestamp,
            String text,
            Boolean deleted
    ) {}
}
