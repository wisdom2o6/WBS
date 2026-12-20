package com.wisdom.wbs.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wisdom.wbs.dto.ChatSummaryRequest;
import com.wisdom.wbs.dto.ChatSummaryRequest.MessageInput;
import com.wisdom.wbs.dto.ChatSummaryResponse;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChatSummaryPromptTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void rejectsMissingConsentOrInvalidLimit() {
        List<MessageInput> msgs = List.of(new MessageInput("m1", "alice", "10:00", "Chào nhóm", false));

        assertThrows(IllegalArgumentException.class, () ->
                ChatSummaryPrompt.validateAndPrepare(new ChatSummaryRequest(20, false, msgs)));
        assertThrows(IllegalArgumentException.class, () ->
                ChatSummaryPrompt.validateAndPrepare(new ChatSummaryRequest(15, true, msgs)));
        assertThrows(IllegalArgumentException.class, () ->
                ChatSummaryPrompt.validateAndPrepare(new ChatSummaryRequest(150, true, msgs)));
    }

    @Test
    void rejectsEmptyAndDeletedOnlyChat() {
        assertThrows(IllegalArgumentException.class, () ->
                ChatSummaryPrompt.validateAndPrepare(new ChatSummaryRequest(20, true, List.of())));
        assertThrows(IllegalArgumentException.class, () ->
                ChatSummaryPrompt.validateAndPrepare(new ChatSummaryRequest(20, true, List.of(
                        new MessageInput("m1", "alice", "10:00", "[Tin nhắn đã bị xóa]", false),
                        new MessageInput("m2", "bob", "10:01", "Nội dung cũ", true),
                        new MessageInput("m3", "carol", "10:02", "   ", false)
                ))));
    }

    @Test
    void enforcesMessageCountAndCharacterLimits() {
        List<MessageInput> tooMany = new ArrayList<>();
        for (int i = 0; i < 21; i++) {
            tooMany.add(new MessageInput("m" + i, "alice", "10:00", "Tin " + i, false));
        }
        assertThrows(IllegalArgumentException.class, () ->
                ChatSummaryPrompt.validateAndPrepare(new ChatSummaryRequest(20, true, tooMany)));

        List<MessageInput> longSingle = List.of(
                new MessageInput("m1", "alice", "10:00", "a".repeat(ChatSummaryPrompt.MAX_MESSAGE_CHARS + 1), false));
        assertThrows(IllegalArgumentException.class, () ->
                ChatSummaryPrompt.validateAndPrepare(new ChatSummaryRequest(20, true, longSingle)));

        List<MessageInput> tooLongTotal = new ArrayList<>();
        for (int i = 0; i < 13; i++) {
            tooLongTotal.add(new MessageInput("m" + i, "alice", "10:00", "x".repeat(2000), false));
        }
        assertThrows(IllegalArgumentException.class, () ->
                ChatSummaryPrompt.validateAndPrepare(new ChatSummaryRequest(20, true, tooLongTotal)));
    }

    @Test
    void excludesDeletedMessagesAndFiltersFakeSourceIds() {
        ChatSummaryPrompt.PreparedChat prepared = ChatSummaryPrompt.validateAndPrepare(
                new ChatSummaryRequest(20, true, List.of(
                        new MessageInput("real-1", "Minh", "09:10", "Thống nhất dùng PostgreSQL", false),
                        new MessageInput("del-1", "An", "09:11", "bí mật đã xóa", true),
                        new MessageInput("real-2", "Lan", "09:12", "Em sẽ cập nhật tài liệu API", false)
                )));

        assertEquals(2, prepared.messages().size());
        assertFalse(prepared.allowedSources().containsKey("del-1"));
        assertTrue(prepared.allowedSources().containsKey("real-1"));

        String raw = """
                ```json
                {
                  "overview": "",
                  "decisions": [{ "text": "Dùng PostgreSQL", "sourceIds": ["real-1", "fake-id", "del-1"] }],
                  "actionItems": [{ "text": "Cập nhật tài liệu API", "sourceIds": ["real-2", "real-2"] }],
                  "openIssues": []
                }
                ```
                """;
        ChatSummaryResponse response = ChatSummaryPrompt.parseAndValidateResponse(
                raw, prepared.allowedSources(), prepared.messages().size(), mapper);

        assertEquals(ChatSummaryPrompt.EMPTY_LABEL, response.overview());
        assertEquals(1, response.decisions().size());
        assertEquals(1, response.decisions().getFirst().sources().size());
        assertEquals("real-1", response.decisions().getFirst().sources().getFirst().id());
        assertEquals("Minh", response.decisions().getFirst().sources().getFirst().sender());
        assertEquals(1, response.actionItems().getFirst().sources().size());
        assertTrue(response.openIssues().isEmpty());
        assertEquals(2, response.messageCount());
    }

    @Test
    void rejectsMalformedAiJsonOutput() {
        ChatSummaryPrompt.PreparedChat prepared = ChatSummaryPrompt.validateAndPrepare(
                new ChatSummaryRequest(20, true, List.of(
                        new MessageInput("m1", "alice", "10:00", "Hello", false)
                )));

        assertThrows(IllegalArgumentException.class, () ->
                ChatSummaryPrompt.parseAndValidateResponse("not json", prepared.allowedSources(), 1, mapper));
        assertThrows(IllegalArgumentException.class, () ->
                ChatSummaryPrompt.parseAndValidateResponse("[]", prepared.allowedSources(), 1, mapper));
        assertThrows(IllegalArgumentException.class, () ->
                ChatSummaryPrompt.parseAndValidateResponse("{\"foo\":\"bar\"}", prepared.allowedSources(), 1, mapper));
    }
}
