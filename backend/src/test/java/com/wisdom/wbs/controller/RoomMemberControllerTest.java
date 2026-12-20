package com.wisdom.wbs.controller;

import com.wisdom.wbs.entity.*;
import com.wisdom.wbs.repository.*;
import com.wisdom.wbs.security.RoomPermissionService;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RoomMemberControllerTest {

    @Test
    void cannotKickTheLastRoomOwner() {
        RoomPermissionService permission = mock(RoomPermissionService.class);
        RoomMemberRepository roomMembers = mock(RoomMemberRepository.class);
        WorkspaceMemberRepository workspaceMembers = mock(WorkspaceMemberRepository.class);
        ProjectMemberRepository projectMembers = mock(ProjectMemberRepository.class);
        UserRepository users = mock(UserRepository.class);
        RoomKeyEnvelopeRepository envelopes = mock(RoomKeyEnvelopeRepository.class);
        SimpMessagingTemplate messaging = mock(SimpMessagingTemplate.class);
        RoomMemberController controller = new RoomMemberController(
                permission, roomMembers, workspaceMembers, projectMembers, users, envelopes, messaging);

        UUID workspaceId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID roomId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        User target = User.builder().id(userId).username("target").build();
        Room room = Room.builder()
                .id(roomId)
                .project(Project.builder()
                        .id(projectId)
                        .workspace(Workspace.builder().id(workspaceId).build())
                        .build())
                .build();
        RoomMember membership = RoomMember.builder()
                .id(new RoomMemberId(roomId, userId))
                .room(room).user(target).role(UserRole.OWNER).source("ROOM").build();
        Authentication authentication = mock(Authentication.class);
        when(permission.getRoomOrThrow(roomId)).thenReturn(room);
        when(workspaceMembers.findByIdWorkspaceIdAndIdUserId(workspaceId, userId))
                .thenReturn(Optional.of(WorkspaceMember.builder().role(UserRole.MEMBER).build()));
        when(roomMembers.findByIdRoomIdAndIdUserId(roomId, userId)).thenReturn(Optional.of(membership));
        when(roomMembers.countByIdRoomIdAndRoleAndBlockedFalse(roomId, UserRole.OWNER)).thenReturn(1L);

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> controller.kick(roomId, userId, authentication));

        assertEquals(409, error.getStatusCode().value());
        verify(roomMembers, never()).save(membership);
        verify(envelopes, never()).deleteByIdRoomIdAndIdUserId(roomId, userId);
    }
}
