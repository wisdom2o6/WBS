package com.wisdom.wbs.repository;

import com.wisdom.wbs.entity.ProjectMember;
import com.wisdom.wbs.entity.ProjectMemberId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectMemberRepository extends JpaRepository<ProjectMember, ProjectMemberId> {
    List<ProjectMember> findByIdProjectId(UUID projectId);
    List<ProjectMember> findByIdUserId(UUID userId);
    boolean existsByIdProjectIdAndIdUserId(UUID projectId, UUID userId);
    long countByIdProjectIdAndRole(UUID projectId, com.wisdom.wbs.entity.UserRole role);
    Optional<ProjectMember> findByIdProjectIdAndIdUserId(UUID projectId, UUID userId);
    Optional<ProjectMember> findByProject_IdAndUser_Username(UUID projectId, String username);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM ProjectMember pm WHERE pm.id.projectId = :projectId")
    void deleteByIdProjectId(@Param("projectId") UUID projectId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM ProjectMember pm WHERE pm.id.projectId IN :projectIds")
    void deleteByIdProjectIdIn(@Param("projectIds") Collection<UUID> projectIds);
}