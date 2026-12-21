package com.wisdom.wbs.service;

import com.wisdom.wbs.dto.ChatEventDto;
import com.wisdom.wbs.dto.ChatMessageDTO;
import com.wisdom.wbs.dto.ChatSendRequest;
import com.wisdom.wbs.entity.*;
import com.wisdom.wbs.repository.*;
import com.wisdom.wbs.security.RoomPermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
public class RoomChatService {

    private final RoomRepository roomRepository;
    private final UserRepository userRepository;
    private final RoomMessageRepository messageRepository;
    private final MessageReactionRepository reactionRepository;
    private final RoomFileRepository fileRepository;
    private final RoomKeyEnvelopeRepository keyEnvelopeRepository;
    private final RoomMemberRepository roomMemberRepository;
    private final NotificationService notificationService;
    private final SimpMessagingTemplate messagingTemplate;
    private final RoomPermissionService roomPermissionService;

    // 1. Lấy lịch sử tin nhắn (trả về thứ tự thời gian tăng dần ASC)
    @Transactional(readOnly = true)
    public List<ChatMessageDTO> getHistory(UUID roomId, UUID beforeId, UUID afterId, String principal) {
        return getHistory(roomId, beforeId, afterId, null, principal);
    }

    @Transactional(readOnly = true)
    public List<ChatMessageDTO> getHistory(UUID roomId, UUID beforeId, UUID afterId, Integer limit, String principal) {
        requireAccess(roomId, principal, false);

        List<RoomMessage> raw;
        if (afterId != null) {
            RoomMessage anchor = messageRepository.findById(afterId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            raw = messageRepository.findByRoomIdAndCreatedAtAfterOrderByCreatedAtAsc(roomId, anchor.getCreatedAt());
        } else if (beforeId != null) {
            RoomMessage anchor = messageRepository.findById(beforeId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            raw = new ArrayList<>(messageRepository.findTop50ByRoomIdAndCreatedAtBeforeOrderByCreatedAtDesc(roomId, anchor.getCreatedAt()));
            Collections.reverse(raw);
        } else {
            int safeLimit = limit == null ? 50 : Math.max(1, Math.min(100, limit));
            if (safeLimit == 50) {
                raw = new ArrayList<>(messageRepository.findTop50ByRoomIdOrderByCreatedAtDesc(roomId));
            } else {
                raw = new ArrayList<>(messageRepository.findByRoomIdOrderByCreatedAtDesc(roomId, PageRequest.of(0, safeLimit)));
            }
            Collections.reverse(raw);
        }

        return toDtoList(raw);
    }

    // 2a. Lưu tin nhắn mới (dùng cho @SendTo trong RoomRealtimeController để tránh gửi trùng 2 lần)
    public ChatMessageDTO saveMessageOnly(UUID roomId, ChatSendRequest req, String principal) {
        User sender = requireAccess(roomId, principal, true);

        if (req.getClientMessageId() != null) {
            Optional<RoomMessage> existing = messageRepository.findByRoomIdAndClientMessageId(roomId, req.getClientMessageId());
            if (existing.isPresent()) {
                return toDtoList(List.of(existing.get())).getFirst();
            }
        }

        String attachmentUrl = null;
        if (req.getAttachmentFileId() != null) {
            attachmentUrl = fileRepository.findById(req.getAttachmentFileId())
                    .map(RoomFile::getFileUrl)
                    .orElse(null);
        }

        RoomMessage msg = RoomMessage.builder()
                .roomId(roomId)
                .senderId(sender.getId())
                .senderName(sender.getUsername())
                .content(req.getMessage())
                .clientMessageId(req.getClientMessageId())
                .replyToId(req.getReplyToId())
                .attachmentFileId(req.getAttachmentFileId())
                .attachmentUrl(attachmentUrl)
                .encryptionMode(req.getEncryptionMode() != null ? req.getEncryptionMode() : "E2EE_AES_GCM")
                .keyVersion(req.getKeyVersion() != null ? req.getKeyVersion() : 1)
                .createdAt(Instant.now())
                .build();

        RoomMessage saved = messageRepository.save(msg);
        notifyMentions(roomId, saved, sender, req.getMentionedUserIds(), Boolean.TRUE.equals(req.getMentionAll()));
        return toDtoList(List.of(saved)).getFirst();
    }

    private void notifyMentions(
            UUID roomId,
            RoomMessage saved,
            User sender,
            List<UUID> mentionedUserIds,
            boolean mentionAll) {
        if (!mentionAll && (mentionedUserIds == null || mentionedUserIds.isEmpty())) {
            return;
        }
        try {
            Room room = roomRepository.findById(roomId).orElse(null);
            if (room == null || room.getProject() == null || room.getProject().getWorkspace() == null) {
                return;
            }
            UUID workspaceId = room.getProject().getWorkspace().getId();
            String roomName = room.getName() != null && !room.getName().isBlank() ? room.getName() : "phòng chat";
            String senderName = sender.getFullName() != null && !sender.getFullName().isBlank()
                    ? sender.getFullName()
                    : sender.getUsername();

            Map<UUID, User> recipients = new LinkedHashMap<>();
            if (mentionAll) {
                List<RoomMember> activeMembers = roomMemberRepository.findByIdRoomIdAndBlockedFalse(roomId);
                for (RoomMember member : activeMembers) {
                    User u = member.getUser();
                    if (u != null && !u.getId().equals(sender.getId())) {
                        recipients.put(u.getId(), u);
                    }
                }
            }
            if (mentionedUserIds != null) {
                for (UUID targetId : mentionedUserIds) {
                    if (targetId == null || targetId.equals(sender.getId()) || recipients.containsKey(targetId)) {
                        continue;
                    }
                    userRepository.findById(targetId).ifPresent(target -> {
                        if (roomPermissionService.effectiveRole(roomId, target.getUsername()).isPresent()) {
                            recipients.put(target.getId(), target);
                        }
                    });
                }
            }

            if (recipients.isEmpty()) {
                return;
            }

            Instant now = Instant.now();
            String path = "/room/" + roomId + "/chat?messageId=" + saved.getId();
            String title = mentionAll
                    ? senderName + " đã nhắc @all trong " + roomName
                    : senderName + " đã nhắc đến bạn trong " + roomName;
            String detail = "Nhấn để mở tin nhắn được nhắc trong cuộc trò chuyện.";
            String priority = mentionAll ? "IMPORTANT" : "NORMAL";

            for (User recipient : recipients.values()) {
                AppNotification notification = AppNotification.builder()
                        .workspaceId(workspaceId)
                        .recipientId(recipient.getId())
                        .senderId(sender.getId())
                        .senderName(senderName)
                        .type("CHAT_MENTION")
                        .priority(priority)
                        .title(title)
                        .detail(detail)
                        .path(path)
                        .read(false)
                        .createdAt(now)
                        .build();
                notificationService.createAndPush(notification, recipient.getUsername());
            }
        } catch (Exception ignored) {
            // Không làm gián đoạn việc gửi tin nhắn nếu tạo thông báo nhắc tên gặp lỗi
        }
    }

    // 2b. Lưu và broadcast tin nhắn mới (dùng cho REST POST /messages)
    public ChatMessageDTO sendMessage(UUID roomId, ChatSendRequest req, String principal) {
        ChatMessageDTO dto = saveMessageOnly(roomId, req, principal);
        messagingTemplate.convertAndSend("/topic/room/" + roomId + "/chat", dto);
        return dto;
    }

    // 3. Chỉnh sửa tin nhắn (Chỉ tác giả)
    public ChatMessageDTO editMessage(UUID roomId, UUID messageId, String newContent, String principal) {
        User user = requireAccess(roomId, principal, true);
        RoomMessage msg = getRoomMessage(roomId, messageId);

        if (!user.getId().equals(msg.getSenderId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Chỉ có thể sửa tin nhắn của chính mình");
        }
        if (msg.getDeletedAt() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tin nhắn đã bị xóa");
        }

        msg.setContent(newContent);
        msg.setEditedAt(Instant.now());
        ChatMessageDTO dto = toDtoList(List.of(messageRepository.save(msg))).getFirst();
        broadcastEvent(roomId, "UPDATED", dto);
        return dto;
    }

    // 4. Xóa mềm tin nhắn (Tác giả hoặc OWNER)
    public void deleteMessage(UUID roomId, UUID messageId, String principal) {
        User user = requireAccess(roomId, principal, true);
        RoomMessage msg = getRoomMessage(roomId, messageId);

        boolean isAuthor = user.getId().equals(msg.getSenderId());
        boolean isOwner = roomPermissionService.effectiveRole(roomId, principal)
                .map(role -> role == UserRole.OWNER).orElse(false);
        if (!isAuthor && !isOwner) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Không có quyền xóa tin nhắn này");
        }

        if (msg.getDeletedAt() != null) {
            return;
        }

        msg.setDeletedAt(Instant.now());
        msg.setContent("");
        msg.setPinnedAt(null);
        msg.setPinnedBy(null);
        ChatMessageDTO dto = toDtoList(List.of(messageRepository.save(msg))).getFirst();
        broadcastEvent(roomId, "DELETED", dto);
    }

    // 5. Ghim / Bỏ ghim tin nhắn (OWNER & MEMBER)
    public ChatMessageDTO togglePin(UUID roomId, UUID messageId, boolean pinned, String principal) {
        User user = requireAccess(roomId, principal, true);
        RoomMessage msg = getRoomMessage(roomId, messageId);

        msg.setPinnedAt(pinned ? Instant.now() : null);
        msg.setPinnedBy(pinned ? user.getId() : null);
        ChatMessageDTO dto = toDtoList(List.of(messageRepository.save(msg))).getFirst();
        broadcastEvent(roomId, "PINNED", dto);
        return dto;
    }

    // 6. Toggle Reaction (heart, check, star)
    public ChatMessageDTO toggleReaction(UUID roomId, UUID messageId, String icon, String principal) {
        User user = requireAccess(roomId, principal, true);
        RoomMessage msg = getRoomMessage(roomId, messageId);

        MessageReactionId rid = new MessageReactionId(messageId, user.getId(), icon);
        if (reactionRepository.existsById(rid)) {
            reactionRepository.deleteById(rid);
        } else {
            reactionRepository.save(MessageReaction.builder()
                    .id(rid)
                    .user(user)
                    .createdAt(Instant.now())
                    .build());
        }

        ChatMessageDTO dto = toDtoList(List.of(msg)).getFirst();
        broadcastEvent(roomId, "REACTED", dto);
        return dto;
    }

    // 7. Quản lý khóa E2EE (Public Key & Room Key Envelope)
    public void saveUserPublicKey(String principal, String publicKeyJwk) {
        User user = resolveUser(principal);
        user.setPublicKeyJwk(publicKeyJwk);
        userRepository.save(user);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getRoomKeyEnvelope(UUID roomId, String principal) {
        User user = requireAccess(roomId, principal, false);
        return keyEnvelopeRepository
                .findTopByIdRoomIdAndIdUserIdOrderByIdKeyVersionDesc(roomId, user.getId())
                .map(env -> Map.<String, Object>of(
                        "roomId", roomId,
                        "keyVersion", env.getId().getKeyVersion(),
                        "encryptedRoomKey", env.getEncryptedRoomKey()
                ))
                .orElse(Map.of("roomId", roomId, "keyVersion", 0));
    }

    public void distributeRoomKeys(UUID roomId, int keyVersion, Map<UUID, String> envelopesByUserId, String principal) {
        requireAccess(roomId, principal, true);
        for (UUID userId : envelopesByUserId.keySet()) {
            if (roomPermissionService.effectiveRole(roomId,
                    userRepository.findById(userId).map(User::getUsername).orElse("")).isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Room keys can only be shared with active room members.");
            }
        }
        envelopesByUserId.forEach((uid, encKey) -> {
            RoomKeyEnvelopeId id = new RoomKeyEnvelopeId(roomId, uid, keyVersion);
            keyEnvelopeRepository.save(RoomKeyEnvelope.builder()
                    .id(id)
                    .encryptedRoomKey(encKey)
                    .createdAt(Instant.now())
                    .build());
        });
    }

    // --- Helper Methods ---
    private void broadcastEvent(UUID roomId, String type, ChatMessageDTO payload) {
        // Kênh riêng cho sự kiện sửa/xóa/ghim/reaction để không xung đột kênh nhận tin mới
        messagingTemplate.convertAndSend("/topic/room/" + roomId + "/chat.events", new ChatEventDto(type, payload));
    }

    private RoomMessage getRoomMessage(UUID roomId, UUID messageId) {
        RoomMessage msg = messageRepository.findById(messageId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Tin nhắn không tồn tại"));
        if (!msg.getRoomId().equals(roomId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tin nhắn không thuộc phòng này");
        }
        return msg;
    }

    private User requireAccess(UUID roomId, String principal, boolean requireWrite) {
        if (requireWrite) roomPermissionService.assertCanEdit(roomId, principal);
        else roomPermissionService.assertCanRead(roomId, principal);
        return resolveUser(principal);
    }

    private User resolveUser(String principal) {
        return userRepository.findByUsername(principal)
                .orElseGet(() -> userRepository.findByEmail(principal)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)));
    }

    private List<ChatMessageDTO> toDtoList(List<RoomMessage> messages) {
        if (messages.isEmpty()) return List.of();

        List<UUID> ids = messages.stream().map(RoomMessage::getId).toList();
        Map<UUID, List<MessageReaction>> reactionsByMsg = reactionRepository.findByIdMessageIdIn(ids)
                .stream().collect(Collectors.groupingBy(r -> r.getId().getMessageId()));

        Set<UUID> replyIds = messages.stream().map(RoomMessage::getReplyToId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, RoomMessage> replyMap = replyIds.isEmpty() ? Map.of()
                : messageRepository.findByIdIn(replyIds).stream().collect(Collectors.toMap(RoomMessage::getId, m -> m));

        Set<UUID> fileIds = messages.stream().map(RoomMessage::getAttachmentFileId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, RoomFile> fileMap = fileIds.isEmpty() ? Map.of()
                : fileRepository.findAllById(fileIds).stream().collect(Collectors.toMap(RoomFile::getId, f -> f));

        return messages.stream().map(m -> {
            List<ChatMessageDTO.ReactionGroupDto> reactionGroups = reactionsByMsg.getOrDefault(m.getId(), List.of())
                    .stream()
                    .collect(Collectors.groupingBy(r -> r.getId().getIcon(), LinkedHashMap::new,
                            Collectors.mapping(r -> r.getUser().getUsername(), Collectors.toList())))
                    .entrySet().stream()
                    .map(e -> ChatMessageDTO.ReactionGroupDto.builder().icon(e.getKey()).users(e.getValue()).build())
                    .toList();

            String replyPreview = null;
            if (m.getReplyToId() != null && replyMap.containsKey(m.getReplyToId())) {
                RoomMessage parent = replyMap.get(m.getReplyToId());
                replyPreview = parent.getDeletedAt() != null
                        ? parent.getSenderName() + ": [Tin nhắn đã bị xóa]"
                        : parent.getSenderName() + ": " + parent.getContent();
            }

            ChatMessageDTO.AttachmentDto attachmentDto = null;
            if (m.getAttachmentFileId() != null && fileMap.containsKey(m.getAttachmentFileId())) {
                RoomFile f = fileMap.get(m.getAttachmentFileId());
                attachmentDto = ChatMessageDTO.AttachmentDto.builder()
                        .name(f.getFileName())
                        .url(f.getFileUrl())
                        .type(f.getFileType() != null ? f.getFileType() : "application/octet-stream")
                        .build();
            }

            boolean isDeleted = m.getDeletedAt() != null;
            String displayBody = isDeleted ? "[Tin nhắn đã bị xóa]" : m.getContent();

            return ChatMessageDTO.builder()
                    .id(m.getId().toString())
                    .clientMessageId(m.getClientMessageId())
                    .roomId(m.getRoomId().toString())
                    .senderId(m.getSenderId() != null ? m.getSenderId().toString() : null)
                    .senderName(m.getSenderName())
                    .senderUsername(m.getSenderName())
                    .content(displayBody)
                    .message(displayBody)
                    .attachmentUrl(isDeleted ? null : m.getAttachmentUrl())
                    .timestamp(m.getCreatedAt().toString())
                    .replyToId(isDeleted ? null : m.getReplyToId())
                    .replyTo(isDeleted ? null : replyPreview)
                    .pinned(!isDeleted && m.getPinnedAt() != null)
                    .edited(!isDeleted && m.getEditedAt() != null)
                    .deleted(isDeleted)
                    .encryptionMode(m.getEncryptionMode())
                    .keyVersion(m.getKeyVersion())
                    .reactions(isDeleted ? List.of() : reactionGroups)
                    .attachment(isDeleted ? null : attachmentDto)
                    .build();
        }).toList();
    }
}