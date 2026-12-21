package com.wisdom.wbs.controller;

import com.wisdom.wbs.dto.*;
import com.wisdom.wbs.service.RoomChatService;
import com.wisdom.wbs.security.RoomPermissionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.handler.annotation.SendTo;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.time.Instant;
import java.util.UUID;

@Slf4j
@Controller
@RequiredArgsConstructor
public class RoomRealtimeController {

    private final RoomChatService roomChatService;
    private final RoomPermissionService roomPermissionService;

    @MessageMapping("/room/{roomId}/canvas.update")
    @SendTo("/topic/room/{roomId}/canvas")
    public CanvasUpdateDTO handleCanvasUpdate(
            @DestinationVariable UUID roomId,
            @Payload CanvasUpdateDTO updatePayload,
            Principal principal) {
        requirePrincipal(principal);
        roomPermissionService.assertCanEdit(roomId, principal.getName());
        
        if (updatePayload.getTimestamp() == null) {
            updatePayload.setTimestamp(System.currentTimeMillis());
        }
        return updatePayload;
    }

    @MessageMapping("/room/{roomId}/presence.cursor")
    @SendTo("/topic/room/{roomId}/presence")
    public PresencePayload handleCursorMove(
            @DestinationVariable UUID roomId,
            @Payload PresencePayload presence,
            Principal principal) {
        requirePrincipal(principal);
        roomPermissionService.assertCanRead(roomId, principal.getName());
        presence.setUserId(principal.getName());
        return presence;
    }

    @MessageMapping("/room/{roomId}/chat.send")
    @SendTo("/topic/room/{roomId}/chat")
    public ChatMessageDTO handleChatMessage(
            @DestinationVariable UUID roomId,
            @Payload ChatMessageDTO message,
            Principal principal) {
        requirePrincipal(principal);
        roomPermissionService.assertCanEdit(roomId, principal.getName());
        String text = message.getContent() != null ? message.getContent() : message.getMessage();
        ChatSendRequest req = new ChatSendRequest();
        req.setClientMessageId(message.getClientMessageId());
        req.setMessage(text);
        req.setReplyToId(message.getReplyToId());
        req.setAttachmentFileId(message.getAttachmentFileId());
        req.setEncryptionMode(message.getEncryptionMode());
        req.setKeyVersion(message.getKeyVersion());
        req.setMentionedUserIds(message.getMentionedUserIds());
        req.setMentionAll(message.getMentionAll());

        String identifier = principal.getName();
        return roomChatService.saveMessageOnly(roomId, req, identifier);
    }

    private void requirePrincipal(Principal principal) {
        if (principal == null) {
            throw new org.springframework.security.access.AccessDeniedException("Authentication is required.");
        }
    }

}