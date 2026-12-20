package com.wisdom.wbs.repository;

import com.wisdom.wbs.entity.RoomDocument;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface RoomDocumentRepository extends JpaRepository<RoomDocument, UUID> {
    List<RoomDocument> findByWorkspaceIdOrderByUpdatedAtDesc(UUID workspaceId);
    List<RoomDocument> findByWorkspaceIdAndRoomIdOrderByUpdatedAtDesc(UUID workspaceId, UUID roomId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM RoomDocument d WHERE d.roomId IN :roomIds")
    void deleteByRoomIdIn(@Param("roomIds") Collection<UUID> roomIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM RoomDocument d WHERE d.projectId = :projectId")
    void deleteByProjectId(@Param("projectId") UUID projectId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM RoomDocument d WHERE d.workspaceId = :workspaceId")
    void deleteByWorkspaceId(@Param("workspaceId") UUID workspaceId);
}