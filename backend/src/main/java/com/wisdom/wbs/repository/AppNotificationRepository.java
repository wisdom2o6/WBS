package com.wisdom.wbs.repository;

import com.wisdom.wbs.entity.AppNotification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface AppNotificationRepository extends JpaRepository<AppNotification, UUID> {
    List<AppNotification> findTop100ByWorkspaceIdAndRecipientIdOrderByCreatedAtDesc(UUID workspaceId, UUID recipientId);
    List<AppNotification> findByWorkspaceIdAndRecipientIdAndReadFalse(UUID workspaceId, UUID recipientId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM AppNotification n WHERE n.workspaceId = :workspaceId")
    void deleteByWorkspaceId(@Param("workspaceId") UUID workspaceId);
}
