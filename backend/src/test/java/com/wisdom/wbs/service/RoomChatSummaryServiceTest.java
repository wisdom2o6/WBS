package com.wisdom.wbs.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wisdom.wbs.dto.ChatSummaryRequest;
import com.wisdom.wbs.dto.ChatSummaryRequest.MessageInput;
import com.wisdom.wbs.dto.ChatSummaryResponse;
import com.wisdom.wbs.security.RoomPermissionService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RoomChatSummaryServiceTest {
    private final RoomPermissionService permissions = mock(RoomPermissionService.class);
    private final DocumentAiService gemini = mock(DocumentAiService.class);
    private final RoomChatSummaryService service = new RoomChatSummaryService(permissions, gemini, new ObjectMapper());
    private final UUID roomId = UUID.randomUUID();

    private ChatSummaryRequest validRequest() {
        return new ChatSummaryRequest(20, true, List.of(
                new MessageInput("msg-101", "Trí", "14:00", "Chốt deadline thứ 6", false)
        ));
    }

    @Test
    void deniedUserCannotCallGeminiAfterRemoval() {
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "You no longer have access to this room."))
                .when(permissions).assertCanRead(roomId, "kicked-user");

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.summarize(roomId, "kicked-user", validRequest()));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verifyNoInteractions(gemini);
    }

    @Test
    void emptyChatDoesNotCallGemini() {
        assertThrows(IllegalArgumentException.class, () ->
                service.summarize(roomId, "member", new ChatSummaryRequest(20, true, List.of())));

        verify(permissions).assertCanRead(roomId, "member");
        verifyNoInteractions(gemini);
    }

    @Test
    void propagatesGeminiFailure() {
        when(gemini.callGemini(eq("member"), anyString(), anyString(), anyInt(), any(Duration.class)))
                .thenThrow(new DocumentAiService.Failure(HttpStatus.TOO_MANY_REQUESTS, "AI provider quota reached. Try again later."));

        DocumentAiService.Failure failure = assertThrows(DocumentAiService.Failure.class, () ->
                service.summarize(roomId, "member", validRequest()));

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, failure.status());
    }

    @Test
    void rejectsInvalidJsonFromGemini() {
        when(gemini.callGemini(eq("member"), anyString(), anyString(), anyInt(), any(Duration.class)))
                .thenReturn("xin lỗi tôi không trả JSON");

        DocumentAiService.Failure failure = assertThrows(DocumentAiService.Failure.class, () ->
                service.summarize(roomId, "member", validRequest()));

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, failure.status());
    }

    @Test
    void returnsVerifiedSummaryFromGemini() {
        when(gemini.callGemini(eq("member"), anyString(), anyString(), anyInt(), any(Duration.class)))
                .thenReturn("""
                        {
                          "overview": "Nhóm chốt deadline.",
                          "decisions": [{ "text": "Deadline là thứ 6", "sourceIds": ["msg-101", "invented"] }],
                          "actionItems": [],
                          "openIssues": []
                        }
                        """);

        ChatSummaryResponse res = service.summarize(roomId, "member", validRequest());
        assertEquals("Nhóm chốt deadline.", res.overview());
        assertEquals(1, res.decisions().size());
        assertEquals(1, res.decisions().getFirst().sources().size());
        assertEquals("msg-101", res.decisions().getFirst().sources().getFirst().id());
        assertTrue(res.actionItems().isEmpty());
        assertTrue(res.openIssues().isEmpty());
    }
}
