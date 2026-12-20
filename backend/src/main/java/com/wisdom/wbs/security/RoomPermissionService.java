package com.wisdom.wbs.security;

import com.wisdom.wbs.entity.Room;
import com.wisdom.wbs.entity.RoomMember;
import com.wisdom.wbs.entity.WorkspaceMember;
import com.wisdom.wbs.entity.UserRole;
import com.wisdom.wbs.repository.ProjectMemberRepository;
import com.wisdom.wbs.repository.ProjectRepository;
import com.wisdom.wbs.repository.RoomMemberRepository;
import com.wisdom.wbs.repository.RoomRepository;
import com.wisdom.wbs.repository.WorkspaceMemberRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

@Service("roomSecurity")
@Transactional(readOnly = true)
public class RoomPermissionService {

    private final RoomRepository roomRepository;
    private final ProjectMemberRepository projectMemberRepository;
    private final WorkspaceMemberRepository workspaceMemberRepository;
    private final RoomMemberRepository roomMemberRepository;
    private final ProjectRepository projectRepository;

    public RoomPermissionService(
            RoomRepository roomRepository,
            ProjectMemberRepository projectMemberRepository,
            WorkspaceMemberRepository workspaceMemberRepository,
            RoomMemberRepository roomMemberRepository,
            ProjectRepository projectRepository) {
        this.roomRepository = roomRepository;
        this.projectMemberRepository = projectMemberRepository;
        this.workspaceMemberRepository = workspaceMemberRepository;
        this.roomMemberRepository = roomMemberRepository;
        this.projectRepository = projectRepository;
    }

    public boolean canRead(UUID roomId, String username) {
        return effectiveRole(roomId, username).isPresent();
    }

    public boolean canEdit(UUID roomId, String username) {
        return effectiveRole(roomId, username).filter(role -> role != UserRole.VIEWER).isPresent();
    }

    public boolean canManageMembers(UUID roomId, String username) {
        Room room = roomRepository.findById(roomId).orElse(null);
        if (room == null || room.getProject() == null) return false;
        UUID workspaceId = room.getProject().getWorkspace().getId();
        Optional<WorkspaceMember> workspaceMember = workspaceMemberRepository
                .findByWorkspace_IdAndUser_Username(workspaceId, username);
        if (workspaceMember.isEmpty()) return false;
        if (workspaceMember.get().getRole() == UserRole.OWNER) return true;
        boolean projectOwner = projectMemberRepository
                .findByProject_IdAndUser_Username(room.getProject().getId(), username)
                .map(member -> member.getRole() == UserRole.OWNER)
                .orElse(false);
        if (projectOwner) return true;
        return roomMemberRepository.findByRoom_IdAndUser_Username(roomId, username)
                .map(member -> !member.isBlocked() && member.getRole() == UserRole.OWNER)
                .orElse(false);
    }

    public boolean canReadWorkspace(UUID workspaceId, String username) {
        return workspaceMemberRepository.findByWorkspace_IdAndUser_Username(workspaceId, username).isPresent();
    }

    public boolean canEditWorkspace(UUID workspaceId, String username) {
        return workspaceMemberRepository.findByWorkspace_IdAndUser_Username(workspaceId, username)
                .map(member -> member.getRole() != UserRole.VIEWER)
                .orElse(false);
    }

    public boolean canReadProject(UUID projectId, String username) {
        return projectRepository.findById(projectId).map(project -> {
            UUID workspaceId = project.getWorkspace().getId();
            Optional<WorkspaceMember> workspaceMember = workspaceMemberRepository
                    .findByWorkspace_IdAndUser_Username(workspaceId, username);
            return workspaceMember.isPresent()
                    && (workspaceMember.get().getRole() == UserRole.OWNER
                    || projectMemberRepository.findByProject_IdAndUser_Username(projectId, username).isPresent());
        }).orElse(false);
    }

    public boolean canEditProject(UUID projectId, String username) {
        return projectRepository.findById(projectId).map(project -> {
            UUID workspaceId = project.getWorkspace().getId();
            Optional<WorkspaceMember> workspaceMember = workspaceMemberRepository
                    .findByWorkspace_IdAndUser_Username(workspaceId, username);
            return workspaceMember.isPresent()
                    && (workspaceMember.get().getRole() == UserRole.OWNER
                    || projectMemberRepository.findByProject_IdAndUser_Username(projectId, username)
                    .map(member -> member.getRole() != UserRole.VIEWER).orElse(false));
        }).orElse(false);
    }

    public Optional<UserRole> effectiveRole(UUID roomId, String username) {
        Room room = roomRepository.findById(roomId).orElse(null);
        if (room == null || room.getProject() == null || room.getProject().getWorkspace() == null) {
            return Optional.empty();
        }

        UUID workspaceId = room.getProject().getWorkspace().getId();
        var workspaceMember = workspaceMemberRepository.findByWorkspace_IdAndUser_Username(workspaceId, username);
        if (workspaceMember.isEmpty()) return Optional.empty();
        if (workspaceMember.get().getRole() == UserRole.OWNER) return Optional.of(UserRole.OWNER);

        Optional<RoomMember> roomMember = roomMemberRepository.findByRoom_IdAndUser_Username(roomId, username);
        if (roomMember.isPresent()) {
            return roomMember.get().isBlocked()
                    ? Optional.empty()
                    : Optional.of(roomMember.get().getRole());
        }

        return projectMemberRepository.findByProject_IdAndUser_Username(room.getProject().getId(), username)
                .map(member -> member.getRole());
    }

    public void assertCanReadWorkspace(UUID workspaceId, String username) {
        if (!canReadWorkspace(workspaceId, username)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not a workspace member.");
        }
    }

    public void assertCanEditWorkspace(UUID workspaceId, String username) {
        if (!canEditWorkspace(workspaceId, username)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot modify this workspace.");
        }
    }

    public void assertCanReadProject(UUID projectId, String username) {
        if (!canReadProject(projectId, username)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this project.");
        }
    }

    public void assertCanEditProject(UUID projectId, String username) {
        if (!canEditProject(projectId, username)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot modify this project.");
        }
    }

    public void assertCanRead(UUID roomId, String username) {
        if (!canRead(roomId, username)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You no longer have access to this room.");
        }
    }

    public void assertCanEdit(UUID roomId, String username) {
        if (!canEdit(roomId, username)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This account cannot modify this room.");
        }
    }

    public void assertCanManageMembers(UUID roomId, String username) {
        if (!canManageMembers(roomId, username)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Room owner permission is required.");
        }
    }

    public Room getRoomOrThrow(UUID roomId) {
        return roomRepository.findById(roomId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Room does not exist."));
    }
}
