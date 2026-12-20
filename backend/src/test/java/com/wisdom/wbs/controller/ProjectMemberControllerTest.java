package com.wisdom.wbs.controller;

import com.wisdom.wbs.entity.*;
import com.wisdom.wbs.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProjectMemberControllerTest {

    @Test
    void cannotUnassignTheLastProjectOwner() {
        ProjectRepository projects = mock(ProjectRepository.class);
        ProjectMemberRepository projectMembers = mock(ProjectMemberRepository.class);
        WorkspaceMemberRepository workspaceMembers = mock(WorkspaceMemberRepository.class);
        RoomRepository rooms = mock(RoomRepository.class);
        RoomMemberRepository roomMembers = mock(RoomMemberRepository.class);
        RoomKeyEnvelopeRepository envelopes = mock(RoomKeyEnvelopeRepository.class);
        UserRepository users = mock(UserRepository.class);
        SimpMessagingTemplate messaging = mock(SimpMessagingTemplate.class);
        ProjectMemberController controller = new ProjectMemberController(
                projects, projectMembers, workspaceMembers, rooms, roomMembers, envelopes, users, messaging);

        UUID workspaceId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        User actor = User.builder().id(UUID.randomUUID()).username("project-owner").build();
        User target = User.builder().id(UUID.randomUUID()).username("target").build();
        Workspace workspace = Workspace.builder().id(workspaceId).build();
        Project project = Project.builder().id(projectId).workspace(workspace).build();
        ProjectMember actorMembership = ProjectMember.builder()
                .id(new ProjectMemberId(projectId, actor.getId()))
                .project(project).user(actor).role(UserRole.OWNER).build();
        ProjectMember targetMembership = ProjectMember.builder()
                .id(new ProjectMemberId(projectId, target.getId()))
                .project(project).user(target).role(UserRole.OWNER).build();
        Authentication authentication = mock(Authentication.class);
        when(authentication.getName()).thenReturn(actor.getUsername());
        when(projects.findById(projectId)).thenReturn(Optional.of(project));
        when(users.findByUsername(actor.getUsername())).thenReturn(Optional.of(actor));
        when(workspaceMembers.findByIdWorkspaceIdAndIdUserId(workspaceId, actor.getId()))
                .thenReturn(Optional.of(WorkspaceMember.builder().role(UserRole.MEMBER).build()));
        when(projectMembers.findByIdProjectIdAndIdUserId(projectId, actor.getId()))
                .thenReturn(Optional.of(actorMembership));
        when(projectMembers.findByIdProjectIdAndIdUserId(projectId, target.getId()))
                .thenReturn(Optional.of(targetMembership));
        when(projectMembers.countByIdProjectIdAndRole(projectId, UserRole.OWNER)).thenReturn(1L);

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> controller.unassignMember(projectId, target.getId(), authentication));

        assertEquals(409, error.getStatusCode().value());
        verify(projectMembers, never()).delete(targetMembership);
    }
}
