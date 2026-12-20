package com.wisdom.wbs.repository;

import com.wisdom.wbs.entity.WorkspaceTask;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface WorkspaceTaskRepository extends JpaRepository<WorkspaceTask, UUID> {
    List<WorkspaceTask> findByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);
    List<WorkspaceTask> findByWorkspaceIdAndAssigneeIdOrWorkspaceIdAndCreatedByIdOrderByCreatedAtDesc(
            UUID workspaceId1, UUID assigneeId, UUID workspaceId2, UUID createdById
    );
}
