package com.wisdom.wbs.controller;

import com.wisdom.wbs.entity.*;
import com.wisdom.wbs.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkspaceMemberControllerTest {

    private final WorkspaceRepository workspaceRepository = mock(WorkspaceRepository.class);
    private final ProjectRepository projectRepository = mock(ProjectRepository.class);
    private final RoomRepository roomRepository = mock(RoomRepository.class);
    private final WorkspaceMemberRepository memberRepository = mock(WorkspaceMemberRepository.class);
    private final ProjectMemberRepository projectMemberRepository = mock(ProjectMemberRepository.class);
    private final RoomMemberRepository roomMemberRepository = mock(RoomMemberRepository.class);
    private final RoomKeyEnvelopeRepository roomKeyEnvelopeRepository = mock(RoomKeyEnvelopeRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
    private final WorkspaceMemberController controller = new WorkspaceMemberController(
            workspaceRepository, projectRepository, roomRepository, memberRepository,
            projectMemberRepository, roomMemberRepository, roomKeyEnvelopeRepository,
            userRepository, messagingTemplate);

    private final UUID workspaceId = UUID.randomUUID();
    private final User actor = User.builder().id(UUID.randomUUID()).username("actor").build();
    private final User target = User.builder().id(UUID.randomUUID()).username("target").build();
    private final Workspace workspace = Workspace.builder().id(workspaceId).owner(target).build();
    private final WorkspaceMember actorMembership = WorkspaceMember.builder()
            .id(new WorkspaceMemberId(workspaceId, actor.getId()))
            .workspace(workspace).user(actor).role(UserRole.OWNER).build();
    private final WorkspaceMember targetMembership = WorkspaceMember.builder()
            .id(new WorkspaceMemberId(workspaceId, target.getId()))
            .workspace(workspace).user(target).role(UserRole.OWNER).build();
    private final Authentication authentication = mock(Authentication.class);

    @BeforeEach
    void setUp() {
        when(authentication.getName()).thenReturn("actor");
        when(userRepository.findByUsername("actor")).thenReturn(Optional.of(actor));
        when(memberRepository.findByIdWorkspaceIdAndIdUserId(workspaceId, actor.getId()))
                .thenReturn(Optional.of(actorMembership));
    }

    @Test
    void cannotKickTheLastWorkspaceOwner() {
        when(memberRepository.findByIdWorkspaceIdAndIdUserId(workspaceId, target.getId()))
                .thenReturn(Optional.of(targetMembership));
        when(memberRepository.countByIdWorkspaceIdAndRole(workspaceId, UserRole.OWNER)).thenReturn(1L);

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> controller.kick(workspaceId, target.getId(), authentication));

        assertEquals(409, error.getStatusCode().value());
        verify(memberRepository, never()).delete(targetMembership);
    }

    @Test
    void transferringPrimaryOwnerRoleKeepsWorkspaceOwnerPointerConsistent() {
        when(memberRepository.findByIdWorkspaceIdAndIdUserId(workspaceId, target.getId()))
                .thenReturn(Optional.of(targetMembership));
        when(memberRepository.countByIdWorkspaceIdAndRole(workspaceId, UserRole.OWNER)).thenReturn(2L);
        when(memberRepository.save(targetMembership)).thenReturn(targetMembership);
        when(memberRepository.findByIdWorkspaceId(workspaceId))
                .thenReturn(List.of(actorMembership, targetMembership));
        when(workspaceRepository.findById(workspaceId)).thenReturn(Optional.of(workspace));

        Map<String, Object> response = controller.updateRole(workspaceId, target.getId(),
                Map.of("role", "MEMBER"), authentication);

        assertEquals("MEMBER", response.get("role"));
        assertEquals(actor.getId(), workspace.getOwner().getId());
        assertEquals(UserRole.OWNER, actorMembership.getRole());
    }
}
