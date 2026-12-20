package com.wisdom.wbs.repository;

import com.wisdom.wbs.entity.RoomKeyEnvelope;
import com.wisdom.wbs.entity.RoomKeyEnvelopeId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface RoomKeyEnvelopeRepository extends JpaRepository<RoomKeyEnvelope, RoomKeyEnvelopeId> {
    Optional<RoomKeyEnvelope> findTopByIdRoomIdAndIdUserIdOrderByIdKeyVersionDesc(UUID roomId, UUID userId);

    void deleteByIdRoomIdAndIdUserId(UUID roomId, UUID userId);

    void deleteByIdUserId(UUID userId);

    java.util.List<RoomKeyEnvelope> findByIdUserId(UUID userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM RoomKeyEnvelope e WHERE e.id.roomId IN :roomIds")
    void deleteByIdRoomIdIn(@Param("roomIds") Collection<UUID> roomIds);
}