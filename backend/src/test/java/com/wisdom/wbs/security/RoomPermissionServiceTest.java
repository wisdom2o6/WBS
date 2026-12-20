package com.wisdom.wbs.security;

import com.wisdom.wbs.entity.*;
import com.wisdom.wbs.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.*;

class RoomPermissionServiceTest {

    private final RoomRepository roomRepository = mock(RoomRepository.class);
    private final ProjectMemberRepository projectMemberRepository = mock(ProjectMemberRepository.class);
    private final WorkspaceMemberRepository workspaceMemberRepository = mock(WorkspaceMemberRepository.class);
    private final RoomMemberRepository roomMemberRepository = mock(RoomMemberRepository.class);
    private final ProjectRepository projectRepository = mock(ProjectRepository.class);
    private final RoomPermissionService permissions = new RoomPermissionService(
            roomRepository, projectMemberRepository, workspaceMemberRepository,
            roomMemberRepository, projectRepository);

    private final UUID roomId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private final UUID workspaceId = UUID.randomUUID();
    private final String username = "removed-user";

    @BeforeEach
    void setUp() {
        Workspace workspace = Workspace.builder().id(workspaceId).build();
        Project project = Project.builder().id(projectId).workspace(workspace).build();
        when(roomRepository.findById(roomId))
                .thenReturn(Optional.of(Room.builder().id(roomId).project(project).build()));
    }

    @Test
    void blockedRoomMembershipDoesNotFallBackToProjectMembership() {
        when(workspaceMemberRepository.findByWorkspace_IdAndUser_Username(workspaceId, username))
                .thenReturn(Optional.of(WorkspaceMember.builder().role(UserRole.MEMBER).build()));
        when(roomMemberRepository.findByRoom_IdAndUser_Username(roomId, username))
                .thenReturn(Optional.of(RoomMember.builder().blocked(true).build()));
        when(projectMemberRepository.findByProject_IdAndUser_Username(projectId, username))
                .thenReturn(Optional.of(ProjectMember.builder().role(UserRole.OWNER).build()));

        assertFalse(permissions.canRead(roomId, username));
        verify(projectMemberRepository, never()).findByProject_IdAndUser_Username(projectId, username);
    }

    @Test
    void removedWorkspaceMembershipImmediatelyRevokesRoomAccess() {
        when(workspaceMemberRepository.findByWorkspace_IdAndUser_Username(workspaceId, username))
                .thenReturn(Optional.empty());

        assertFalse(permissions.canRead(roomId, username));
        verifyNoInteractions(roomMemberRepository, projectMemberRepository);
    }

    @Test
    void removedProjectMembershipRevokesInheritedRoomAccess() {
        when(workspaceMemberRepository.findByWorkspace_IdAndUser_Username(workspaceId, username))
                .thenReturn(Optional.of(WorkspaceMember.builder().role(UserRole.MEMBER).build()));
        when(roomMemberRepository.findByRoom_IdAndUser_Username(roomId, username))
                .thenReturn(Optional.empty());
        when(projectMemberRepository.findByProject_IdAndUser_Username(projectId, username))
                .thenReturn(Optional.empty());

        assertFalse(permissions.canRead(roomId, username));
    }

    @Test
    void orphanedProjectMembershipCannotBypassRemovedWorkspaceMembership() {
        Project project = Project.builder()
                .id(projectId)
                .workspace(Workspace.builder().id(workspaceId).build())
                .build();
        when(projectRepository.findById(projectId)).thenReturn(Optional.of(project));
        when(workspaceMemberRepository.findByWorkspace_IdAndUser_Username(workspaceId, username))
                .thenReturn(Optional.empty());

        assertFalse(permissions.canReadProject(projectId, username));
        assertFalse(permissions.canEditProject(projectId, username));
        verifyNoInteractions(projectMemberRepository);
    }
}
