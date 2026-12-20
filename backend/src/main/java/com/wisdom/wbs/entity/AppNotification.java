package com.wisdom.wbs.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "app_notifications")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AppNotification {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(name = "recipient_id", nullable = false)
    private UUID recipientId;

    @Column(name = "sender_id")
    private UUID senderId;

    @Column(name = "sender_name", nullable = false)
    private String senderName;

    @Builder.Default
    @Column(nullable = false, length = 40)
    private String type = "ANNOUNCEMENT";

    @Builder.Default
    @Column(nullable = false, length = 20)
    private String priority = "NORMAL";

    @Column(nullable = false)
    private String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String detail;

    @Builder.Default
    @Column(nullable = false, length = 500)
    private String path = "/notifications";

    @Column(name = "related_task_id")
    private UUID relatedTaskId;

    @Builder.Default
    @Column(name = "is_read", nullable = false)
    private boolean read = false;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
