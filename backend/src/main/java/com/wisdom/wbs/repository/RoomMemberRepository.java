package com.wisdom.wbs.repository;

import com.wisdom.wbs.entity.RoomMember;
import com.wisdom.wbs.entity.RoomMemberId;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RoomMemberRepository extends JpaRepository<RoomMember, RoomMemberId> {
    @EntityGraph(attributePaths = {"user"})
    List<RoomMember> findByIdRoomId(UUID roomId);

    @EntityGraph(attributePaths = {"user"})
    List<RoomMember> findByIdRoomIdAndBlockedFalse(UUID roomId);

    Optional<RoomMember> findByIdRoomIdAndIdUserId(UUID roomId, UUID userId);

    Optional<RoomMember> findByRoom_IdAndUser_Username(UUID roomId, String username);

    List<RoomMember> findByIdUserId(UUID userId);

    long countByIdRoomIdAndRoleAndBlockedFalse(UUID roomId, com.wisdom.wbs.entity.UserRole role);

    void deleteByIdUserId(UUID userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM RoomMember rm WHERE rm.id.roomId IN :roomIds")
    void deleteByIdRoomIdIn(@Param("roomIds") Collection<UUID> roomIds);
}
