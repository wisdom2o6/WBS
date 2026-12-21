package com.wisdom.wbs.repository;

import com.wisdom.wbs.entity.Room;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface RoomRepository extends JpaRepository<Room, UUID> {
    
    // Add this method to resolve the compilation error
    List<Room> findByProjectId(UUID projectId);
    
    List<Room> findByProjectWorkspaceId(UUID workspaceId);

    boolean existsByIdAndProjectWorkspaceId(UUID roomId, UUID workspaceId);
}