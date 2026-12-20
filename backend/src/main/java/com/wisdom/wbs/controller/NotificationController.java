package com.wisdom.wbs.controller;

import com.wisdom.wbs.dto.CreateAnnouncementRequest;
import com.wisdom.wbs.dto.NotificationDTO;
import com.wisdom.wbs.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @GetMapping("/api/v1/workspaces/{workspaceId}/notifications")
    public List<NotificationDTO> list(@PathVariable UUID workspaceId, Authentication auth) {
        return notificationService.listForUser(workspaceId, auth.getName());
    }

    @PostMapping("/api/v1/workspaces/{workspaceId}/notifications/announcements")
    public ResponseEntity<List<NotificationDTO>> sendAnnouncement(
            @PathVariable UUID workspaceId,
            @RequestBody CreateAnnouncementRequest request,
            Authentication auth) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(notificationService.createAnnouncement(workspaceId, request, auth.getName()));
    }

    @PatchMapping("/api/v1/notifications/{notificationId}/read")
    public NotificationDTO markRead(
            @PathVariable UUID notificationId,
            @RequestBody(required = false) Map<String, Boolean> body,
            Authentication auth) {
        boolean read = body == null || body.getOrDefault("read", true);
        return notificationService.markRead(notificationId, read, auth.getName());
    }

    @PostMapping("/api/v1/workspaces/{workspaceId}/notifications/read-all")
    public ResponseEntity<Void> markAllRead(@PathVariable UUID workspaceId, Authentication auth) {
        notificationService.markAllRead(workspaceId, auth.getName());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/api/v1/notifications/{notificationId}")
    public ResponseEntity<Void> delete(@PathVariable UUID notificationId, Authentication auth) {
        notificationService.deleteNotification(notificationId, auth.getName());
        return ResponseEntity.noContent().build();
    }
}
