package com.wisdom.wbs.repository;

import com.wisdom.wbs.entity.RoomFile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RoomFileRepository extends JpaRepository<RoomFile, UUID> {
    List<RoomFile> findByRoomIdOrderByCreatedAtDesc(UUID roomId);
    List<RoomFile> findByRoomIdInOrderByCreatedAtDesc(Collection<UUID> roomIds);
    Optional<RoomFile> findFirstByFileUrlEndingWith(String suffix);
}