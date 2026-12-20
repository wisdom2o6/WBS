package com.wisdom.wbs.controller;

import com.wisdom.wbs.dto.ChatSummaryRequest;
import com.wisdom.wbs.dto.ChatSummaryResponse;
import com.wisdom.wbs.service.DocumentAiService;
import com.wisdom.wbs.service.RoomChatSummaryService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/rooms")
public class RoomChatSummaryController {
    private final RoomChatSummaryService summaryService;

    public RoomChatSummaryController(RoomChatSummaryService summaryService) {
        this.summaryService = summaryService;
    }

    @PostMapping("/{roomId}/chat-summary")
    public ResponseEntity<?> summarize(
            @PathVariable UUID roomId,
            @RequestBody(required = false) ChatSummaryRequest request,
            Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Vui lòng đăng nhập để sử dụng tính năng tóm tắt chat."));
        }
        ChatSummaryResponse response = summaryService.summarize(roomId, authentication.getName(), request);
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
                .body(Map.of("message", failure.getMessage() != null ? failure.getMessage() : "Không thể tạo bản tóm tắt."));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> handleStatus(ResponseStatusException ex) {
        String message = ex.getReason() != null && !ex.getReason().isBlank()
                ? ex.getReason()
                : "Bạn không có quyền truy cập room này.";
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of("message", message));
    }
}
