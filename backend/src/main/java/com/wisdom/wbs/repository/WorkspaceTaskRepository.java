package com.wisdom.wbs.repository;

import com.wisdom.wbs.entity.WorkspaceTask;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkspaceTaskRepository extends JpaRepository<WorkspaceTask, UUID> {
    List<WorkspaceTask> findByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);
    List<WorkspaceTask> findByWorkspaceIdAndAssigneeIdOrWorkspaceIdAndCreatedByIdOrderByCreatedAtDesc(
            UUID workspaceId1, UUID assigneeId, UUID workspaceId2, UUID createdById
    );
    Optional<WorkspaceTask> findByWorkspaceIdAndSourceKey(UUID workspaceId, String sourceKey);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM WorkspaceTask t WHERE t.projectId = :projectId")
    void deleteByProjectId(@Param("projectId") UUID projectId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM WorkspaceTask t WHERE t.workspaceId = :workspaceId")
    void deleteByWorkspaceId(@Param("workspaceId") UUID workspaceId);
}
