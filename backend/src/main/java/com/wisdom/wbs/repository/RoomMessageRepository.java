package com.wisdom.wbs.repository;

import com.wisdom.wbs.entity.RoomMessage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RoomMessageRepository extends JpaRepository<RoomMessage, UUID> {
    // Giữ lại cho RoomServiceImpl cũ
    Page<RoomMessage> findByRoomId(UUID roomId, Pageable pageable);

    // Các hàm mở rộng Phase 5
    Optional<RoomMessage> findByRoomIdAndClientMessageId(UUID roomId, UUID clientMessageId);
    List<RoomMessage> findTop50ByRoomIdOrderByCreatedAtDesc(UUID roomId);
    List<RoomMessage> findByRoomIdOrderByCreatedAtDesc(UUID roomId, Pageable pageable);
    List<RoomMessage> findTop50ByRoomIdAndCreatedAtBeforeOrderByCreatedAtDesc(UUID roomId, Instant before);
    List<RoomMessage> findByRoomIdAndCreatedAtAfterOrderByCreatedAtAsc(UUID roomId, Instant after);
    List<RoomMessage> findByIdIn(Collection<UUID> ids);

    @Query("SELECT m.id FROM RoomMessage m WHERE m.roomId IN :roomIds")
    List<UUID> findIdsByRoomIdIn(@Param("roomIds") Collection<UUID> roomIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE RoomMessage m SET m.attachmentFileId = NULL, m.attachmentUrl = NULL WHERE m.attachmentFileId = :fileId")
    void clearAttachmentFileId(@Param("fileId") UUID fileId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE RoomMessage m SET m.replyToId = NULL WHERE m.roomId IN :roomIds AND m.replyToId IS NOT NULL")
    void clearReplyToByRoomIdIn(@Param("roomIds") Collection<UUID> roomIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM RoomMessage m WHERE m.roomId IN :roomIds")
    void deleteByRoomIdIn(@Param("roomIds") Collection<UUID> roomIds);
}