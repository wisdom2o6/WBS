package com.wisdom.wbs.service;

import com.wisdom.wbs.dto.CreateAnnouncementRequest;
import com.wisdom.wbs.dto.NotificationDTO;
import com.wisdom.wbs.entity.AppNotification;
import com.wisdom.wbs.entity.User;
import com.wisdom.wbs.entity.UserRole;
import com.wisdom.wbs.entity.WorkspaceMember;
import com.wisdom.wbs.repository.AppNotificationRepository;
import com.wisdom.wbs.repository.UserRepository;
import com.wisdom.wbs.repository.WorkspaceMemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional
public class NotificationService {

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.systemDefault());

    private final AppNotificationRepository notificationRepository;
    private final WorkspaceMemberRepository workspaceMemberRepository;
    private final UserRepository userRepository;
    private final SimpMessagingTemplate messagingTemplate;

    @Transactional(readOnly = true)
    public List<NotificationDTO> listForUser(UUID workspaceId, String principal) {
        User user = resolveUser(principal);
        requireWorkspaceMember(workspaceId, user.getId());
        return notificationRepository
                .findTop100ByWorkspaceIdAndRecipientIdOrderByCreatedAtDesc(workspaceId, user.getId())
                .stream()
                .map(this::toDto)
                .toList();
    }

    public List<NotificationDTO> createAnnouncement(UUID workspaceId, CreateAnnouncementRequest req, String principal) {
        User sender = resolveUser(principal);
        WorkspaceMember senderMember = requireWorkspaceMember(workspaceId, sender.getId());
        if (senderMember.getRole() != UserRole.OWNER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Chỉ Owner mới có quyền gửi thông báo quan trọng.");
        }

        String title = req.getTitle() == null ? "" : req.getTitle().trim();
        String detail = req.getDetail() == null ? "" : req.getDetail().trim();
        if (title.isEmpty() || detail.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tiêu đề và nội dung thông báo không được để trống.");
        }

        String priority = "IMPORTANT".equalsIgnoreCase(req.getPriority()) ? "IMPORTANT" : "NORMAL";
        String target = req.getTarget() == null ? "ALL" : req.getTarget().trim().toUpperCase();

        List<WorkspaceMember> allMembers = workspaceMemberRepository.findByIdWorkspaceId(workspaceId);
        List<User> recipients;
        if ("USER".equals(target)) {
            Set<UUID> requestedIds = new HashSet<>(req.getRecipientIds() != null ? req.getRecipientIds() : List.of());
            if (requestedIds.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Vui lòng chọn ít nhất một người nhận.");
            }
            recipients = allMembers.stream()
                    .map(WorkspaceMember::getUser)
                    .filter(u -> u != null && requestedIds.contains(u.getId()))
                    .toList();
            if (recipients.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không tìm thấy người nhận hợp lệ trong workspace.");
            }
        } else {
            recipients = allMembers.stream()
                    .map(WorkspaceMember::getUser)
                    .filter(Objects::nonNull)
                    .toList();
        }

        Instant now = Instant.now();
        String type = "USER".equals(target) ? "DIRECT_MESSAGE" : "ANNOUNCEMENT";
        String senderName = sender.getFullName() != null && !sender.getFullName().isBlank()
                ? sender.getFullName()
                : sender.getUsername();

        List<NotificationDTO> created = new ArrayList<>();
        for (User recipient : recipients) {
            AppNotification saved = notificationRepository.save(AppNotification.builder()
                    .workspaceId(workspaceId)
                    .recipientId(recipient.getId())
                    .senderId(sender.getId())
                    .senderName(senderName)
                    .type(type)
                    .priority(priority)
                    .title(title)
                    .detail(detail)
                    .path("/notifications")
                    .read(recipient.getId().equals(sender.getId()))
                    .createdAt(now)
                    .build());
            NotificationDTO dto = toDto(saved);
            created.add(dto);
            if (!recipient.getId().equals(sender.getId())) {
                pushToUser(recipient.getUsername(), dto);
            }
        }
        return created;
    }

    public NotificationDTO createAndPush(AppNotification notification, String recipientUsername) {
        if (notification.getCreatedAt() == null) {
            notification.setCreatedAt(Instant.now());
        }
        AppNotification saved = notificationRepository.save(notification);
        NotificationDTO dto = toDto(saved);
        if (recipientUsername != null && !recipientUsername.isBlank()) {
            pushToUser(recipientUsername, dto);
        }
        return dto;
    }

    public NotificationDTO markRead(UUID notificationId, boolean read, String principal) {
        User user = resolveUser(principal);
        AppNotification notification = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Thông báo không tồn tại."));
        if (!user.getId().equals(notification.getRecipientId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Không có quyền cập nhật thông báo này.");
        }
        notification.setRead(read);
        return toDto(notificationRepository.save(notification));
    }

    public void markAllRead(UUID workspaceId, String principal) {
        User user = resolveUser(principal);
        requireWorkspaceMember(workspaceId, user.getId());
        List<AppNotification> unread = notificationRepository
                .findByWorkspaceIdAndRecipientIdAndReadFalse(workspaceId, user.getId());
        unread.forEach(n -> n.setRead(true));
        notificationRepository.saveAll(unread);
    }

    public void deleteNotification(UUID notificationId, String principal) {
        User user = resolveUser(principal);
        AppNotification notification = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Thông báo không tồn tại."));
        if (!user.getId().equals(notification.getRecipientId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Không có quyền xóa thông báo này.");
        }
        notificationRepository.delete(notification);
    }

    public NotificationDTO toDto(AppNotification n) {
        return NotificationDTO.builder()
                .id(n.getId().toString())
                .workspaceId(n.getWorkspaceId().toString())
                .senderId(n.getSenderId() != null ? n.getSenderId().toString() : null)
                .senderName(n.getSenderName())
                .type(n.getType())
                .priority(n.getPriority())
                .title(n.getTitle())
                .detail(n.getDetail())
                .path(n.getPath())
                .relatedTaskId(n.getRelatedTaskId() != null ? n.getRelatedTaskId().toString() : null)
                .read(n.isRead())
                .time(TIME_FMT.format(n.getCreatedAt()))
                .createdAt(n.getCreatedAt().toString())
                .build();
    }

    private void pushToUser(String username, NotificationDTO dto) {
        messagingTemplate.convertAndSendToUser(username, "/queue/notifications", dto);
    }

    private WorkspaceMember requireWorkspaceMember(UUID workspaceId, UUID userId) {
        return workspaceMemberRepository.findByIdWorkspaceIdAndIdUserId(workspaceId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không phải thành viên của workspace này."));
    }

    private User resolveUser(String principal) {
        return userRepository.findByUsername(principal)
                .orElseGet(() -> userRepository.findByEmail(principal)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)));
    }
}
