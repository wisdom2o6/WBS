package com.wisdom.wbs.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wisdom.wbs.dto.ChatSummaryRequest;
import com.wisdom.wbs.dto.ChatSummaryResponse;
import com.wisdom.wbs.security.RoomPermissionService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/** Server-only room chat summarizer. Never persists or logs plaintext chat messages. */
@Service
public class RoomChatSummaryService {
    private static final Duration TIMEOUT = Duration.ofSeconds(45);
    private static final int MAX_OUTPUT_TOKENS = 4096;

    private final RoomPermissionService roomPermissionService;
    private final DocumentAiService documentAiService;
    private final ObjectMapper mapper;

    public RoomChatSummaryService(
            RoomPermissionService roomPermissionService,
            DocumentAiService documentAiService,
            ObjectMapper mapper) {
        this.roomPermissionService = roomPermissionService;
        this.documentAiService = documentAiService;
        this.mapper = mapper;
    }

    public ChatSummaryResponse summarize(UUID roomId, String username, ChatSummaryRequest request) {
        // Re-check room read permission on every call so kicked/blocked users are immediately rejected.
        roomPermissionService.assertCanRead(roomId, username);

        ChatSummaryPrompt.PreparedChat prepared = ChatSummaryPrompt.validateAndPrepare(request);

        String userData;
        try {
            userData = mapper.writeValueAsString(Map.of(
                    "task", "Tóm tắt đoạn chat sau thành JSON gồm overview, decisions, actionItems, openIssues.",
                    "messages", prepared.messages()
            ));
        } catch (IOException e) {
            throw new DocumentAiService.Failure(HttpStatus.BAD_GATEWAY, "Không thể chuẩn bị dữ liệu gửi tới AI.");
        }

        String raw = documentAiService.callGemini(username, ChatSummaryPrompt.SYSTEM, userData, MAX_OUTPUT_TOKENS, TIMEOUT);
        try {
            return ChatSummaryPrompt.parseAndValidateResponse(
                    raw,
                    prepared.allowedSources(),
                    prepared.messages().size(),
                    mapper
            );
        } catch (IllegalArgumentException e) {
            throw new DocumentAiService.Failure(HttpStatus.UNPROCESSABLE_ENTITY, "Kết quả AI không hợp lệ. Vui lòng thử lại.");
        }
    }
}
