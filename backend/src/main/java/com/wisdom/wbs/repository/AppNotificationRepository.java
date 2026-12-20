package com.wisdom.wbs.repository;

import com.wisdom.wbs.entity.AppNotification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AppNotificationRepository extends JpaRepository<AppNotification, UUID> {
    List<AppNotification> findTop100ByWorkspaceIdAndRecipientIdOrderByCreatedAtDesc(UUID workspaceId, UUID recipientId);
    List<AppNotification> findByWorkspaceIdAndRecipientIdAndReadFalse(UUID workspaceId, UUID recipientId);
}
