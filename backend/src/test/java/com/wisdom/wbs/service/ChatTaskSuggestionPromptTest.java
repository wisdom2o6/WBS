package com.wisdom.wbs.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wisdom.wbs.dto.ChatSummaryResponse.SourceRef;
import com.wisdom.wbs.dto.ChatTaskSuggestionResponse.AssignableMember;
import com.wisdom.wbs.dto.ChatTaskSuggestionResponse.TaskSuggestion;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ChatTaskSuggestionPromptTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final UUID roomId = UUID.randomUUID();
    private final AssignableMember tri = new AssignableMember(UUID.randomUUID().toString(), "tri", "Minh Trí");
    private final AssignableMember lan = new AssignableMember(UUID.randomUUID().toString(), "lan", "Lan Nguyễn");
    private final AssignableMember an1 = new AssignableMember(UUID.randomUUID().toString(), "an1", "An");
    private final AssignableMember an2 = new AssignableMember(UUID.randomUUID().toString(), "an2", "An");

    @Test
    void parsesValidSuggestionsAndFiltersInventedSourceIds() {
        String raw = """
                ```json
                {
                  "tasks": [
                    {
                      "title": "Hoàn thiện tài liệu API",
                      "description": "Cập nhật endpoint mới",
                      "assigneeName": "@tri",
                      "due": "2026-12-25",
                      "sourceIds": ["m1", "fake-id", "m1"]
                    },
                    {
                      "title": "Kiểm tra lại UI",
                      "description": "Rà soát màn hình mobile",
                      "assigneeName": "An",
                      "due": "",
                      "sourceIds": ["m2"]
                    }
                  ]
                }
                ```
                """;
        Map<String, SourceRef> allowed = Map.of(
                "m1", new SourceRef("m1", "Lan", "10:00"),
                "m2", new SourceRef("m2", "Trí", "10:05")
        );

        List<TaskSuggestion> result = ChatTaskSuggestionPrompt.parseAndValidateResponse(
                roomId, raw, allowed, List.of(tri, lan, an1, an2), mapper
        );

        assertEquals(2, result.size());
        assertEquals(tri.id(), result.get(0).assigneeId());
        assertEquals("2026-12-25", result.get(0).due());
        assertEquals(1, result.get(0).sources().size());
        assertEquals("m1", result.get(0).sources().getFirst().id());

        // Ambiguous member name "An" must NOT be auto-matched.
        assertNull(result.get(1).assigneeId());
        assertEquals("An", result.get(1).assigneeNameHint());
        assertEquals("", result.get(1).due());
    }

    @Test
    void deduplicatesIdenticalSuggestionKeys() {
        String raw = """
                {
                  "tasks": [
                    { "title": "Viết unit test", "description": "A", "assigneeName": "", "due": "", "sourceIds": ["m1", "m2"] },
                    { "title": "  viết unit test ", "description": "B", "assigneeName": "", "due": "", "sourceIds": ["m2", "m1"] }
                  ]
                }
                """;
        Map<String, SourceRef> allowed = Map.of(
                "m1", new SourceRef("m1", "Lan", "10:00"),
                "m2", new SourceRef("m2", "Trí", "10:05")
        );

        List<TaskSuggestion> result = ChatTaskSuggestionPrompt.parseAndValidateResponse(
                roomId, raw, allowed, List.of(tri), mapper
        );

        assertEquals(1, result.size());
    }

    @Test
    void rejectsMissingTasksField() {
        assertThrows(IllegalArgumentException.class, () ->
                ChatTaskSuggestionPrompt.parseAndValidateResponse(
                        roomId, "{\"overview\": \"nothing\"}", Map.of(), List.of(), mapper
                ));
    }

    @Test
    void buildsDeterministicSuggestionKeyRegardlessOfSourceOrder() {
        String k1 = ChatTaskSuggestionPrompt.buildSuggestionKey(roomId, "Sửa bug Login", List.of("b", "a"));
        String k2 = ChatTaskSuggestionPrompt.buildSuggestionKey(roomId, "  sửa bug login ", List.of("a", "b"));
        assertEquals(k1, k2);
        assertTrue(k1.startsWith("chat:"));
    }
}
