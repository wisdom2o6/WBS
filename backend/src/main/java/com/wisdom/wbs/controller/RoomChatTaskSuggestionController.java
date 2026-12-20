package com.wisdom.wbs.controller;

import com.wisdom.wbs.dto.ApplyChatTaskSuggestionsRequest;
import com.wisdom.wbs.dto.ApplyChatTaskSuggestionsResponse;
import com.wisdom.wbs.dto.ChatTaskSuggestionRequest;
import com.wisdom.wbs.dto.ChatTaskSuggestionResponse;
import com.wisdom.wbs.service.DocumentAiService;
import com.wisdom.wbs.service.RoomChatTaskSuggestionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/rooms")
public class RoomChatTaskSuggestionController {
    private final RoomChatTaskSuggestionService suggestionService;

    public RoomChatTaskSuggestionController(RoomChatTaskSuggestionService suggestionService) {
        this.suggestionService = suggestionService;
    }

    @PostMapping("/{roomId}/chat-task-suggestions")
    public ResponseEntity<?> suggestTasks(
            @PathVariable UUID roomId,
            @RequestBody(required = false) ChatTaskSuggestionRequest request,
            Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Vui lòng đăng nhập để sử dụng tính năng đề xuất task từ chat."));
        }
        ChatTaskSuggestionResponse response = suggestionService.suggestTasks(roomId, authentication.getName(), request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/{roomId}/chat-task-suggestions/apply")
    public ResponseEntity<?> applySuggestions(
            @PathVariable UUID roomId,
            @RequestBody(required = false) ApplyChatTaskSuggestionsRequest request,
            Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Vui lòng đăng nhập để tạo và giao task."));
        }
        ApplyChatTaskSuggestionsResponse response = suggestionService.applySuggestions(roomId, authentication.getName(), request);
        return ResponseEntity.ok(response);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleValidation(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("message", ex.getMessage() != null ? ex.getMessage() : "Yêu cầu không hợp lệ."));
    }

    @ExceptionHandler(DocumentAiService.Failure.class)
    public ResponseEntity<Map<String, String>> handleAiFailure(DocumentAiService.Failure failure) {
        return ResponseEntity.status(failure.status())
                .body(Map.of("message", failure.getMessage() != null ? failure.getMessage() : "Không thể đề xuất task từ chat."));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> handleStatus(ResponseStatusException ex) {
        String message = ex.getReason() != null && !ex.getReason().isBlank()
                ? ex.getReason()
                : "Bạn không có quyền thực hiện thao tác này.";
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of("message", message));
    }
}
