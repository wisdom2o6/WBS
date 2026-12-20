package com.wisdom.wbs.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wisdom.wbs.dto.*;
import com.wisdom.wbs.dto.ChatSummaryRequest.MessageInput;
import com.wisdom.wbs.entity.*;
import com.wisdom.wbs.repository.RoomMemberRepository;
import com.wisdom.wbs.repository.UserRepository;
import com.wisdom.wbs.repository.WorkspaceMemberRepository;
import com.wisdom.wbs.repository.WorkspaceTaskRepository;
import com.wisdom.wbs.security.RoomPermissionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RoomChatTaskSuggestionServiceTest {
    private final RoomPermissionService permissions = mock(RoomPermissionService.class);
    private final DocumentAiService gemini = mock(DocumentAiService.class);
    private final WorkspaceTaskService taskService = mock(WorkspaceTaskService.class);
    private final WorkspaceTaskRepository taskRepo = mock(WorkspaceTaskRepository.class);
    private final WorkspaceMemberRepository wsMemberRepo = mock(WorkspaceMemberRepository.class);
    private final RoomMemberRepository roomMemberRepo = mock(RoomMemberRepository.class);
    private final UserRepository userRepo = mock(UserRepository.class);

    private final RoomChatTaskSuggestionService service = new RoomChatTaskSuggestionService(
            permissions, gemini, taskService, taskRepo, wsMemberRepo, roomMemberRepo, userRepo, new ObjectMapper()
    );

    private final UUID workspaceId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private final UUID roomId = UUID.randomUUID();
    private final UUID ownerId = UUID.randomUUID();
    private final UUID memberId = UUID.randomUUID();

    private User ownerUser;
    private User memberUser;
    private WorkspaceMember ownerWsMember;
    private WorkspaceMember memberWsMember;

    @BeforeEach
    void setup() {
        Workspace ws = Workspace.builder().id(workspaceId).name("WS").build();
        Project project = Project.builder().id(projectId).name("Proj").workspace(ws).build();
        Room room = Room.builder().id(roomId).name("Room").project(project).build();

        ownerUser = User.builder().id(ownerId).username("owner").fullName("Owner User").build();
        memberUser = User.builder().id(memberId).username("member").fullName("Member User").build();

        ownerWsMember = WorkspaceMember.builder()
                .id(new WorkspaceMemberId(workspaceId, ownerId))
                .workspace(ws)
                .user(ownerUser)
                .role(UserRole.OWNER)
                .build();
        memberWsMember = WorkspaceMember.builder()
                .id(new WorkspaceMemberId(workspaceId, memberId))
                .workspace(ws)
                .user(memberUser)
                .role(UserRole.MEMBER)
                .build();

        when(permissions.getRoomOrThrow(roomId)).thenReturn(room);
        when(permissions.canEditWorkspace(workspaceId, "owner")).thenReturn(true);
        when(permissions.canEditProject(projectId, "owner")).thenReturn(true);
        when(permissions.canEdit(roomId, "owner")).thenReturn(true);
        when(permissions.canEditWorkspace(workspaceId, "member")).thenReturn(true);
        when(permissions.canEditProject(projectId, "member")).thenReturn(true);
        when(permissions.canEdit(roomId, "member")).thenReturn(true);
        when(permissions.canEditWorkspace(workspaceId, "viewer")).thenReturn(false);

        when(userRepo.findByUsername("owner")).thenReturn(Optional.of(ownerUser));
        when(userRepo.findByUsername("member")).thenReturn(Optional.of(memberUser));
        when(wsMemberRepo.findByWorkspace_IdAndUser_Username(workspaceId, "owner")).thenReturn(Optional.of(ownerWsMember));
        when(wsMemberRepo.findByWorkspace_IdAndUser_Username(workspaceId, "member")).thenReturn(Optional.of(memberWsMember));
        when(wsMemberRepo.findByIdWorkspaceIdAndIdUserId(workspaceId, ownerId)).thenReturn(Optional.of(ownerWsMember));
        when(wsMemberRepo.findByIdWorkspaceIdAndIdUserId(workspaceId, memberId)).thenReturn(Optional.of(memberWsMember));
        when(wsMemberRepo.findByIdWorkspaceId(workspaceId)).thenReturn(List.of(ownerWsMember, memberWsMember));
        when(roomMemberRepo.findByIdRoomId(roomId)).thenReturn(List.of());
    }

    @Test
    void viewerCannotSuggestTasks() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                service.suggestTasks(roomId, "viewer", new ChatTaskSuggestionRequest(
                        20, true, List.of(new MessageInput("m1", "Owner", "10:00", "Làm task A", false))
                )));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verifyNoInteractions(gemini);
    }

    @Test
    void suggestsTasksAndMatchesUniqueMember() {
        when(gemini.callGemini(eq("owner"), anyString(), anyString(), anyInt(), any(Duration.class)))
                .thenReturn("""
                        {
                          "tasks": [
                            {
                              "title": "Viết tài liệu hướng dẫn",
                              "description": "Ghi rõ cách deploy",
                              "assigneeName": "Member User",
                              "due": "2026-12-30",
                              "sourceIds": ["m1"]
                            }
                          ]
                        }
                        """);

        ChatTaskSuggestionResponse res = service.suggestTasks(roomId, "owner", new ChatTaskSuggestionRequest(
                20, true, List.of(new MessageInput("m1", "Owner", "10:00", "Member User viết tài liệu hướng dẫn trước 2026-12-30", false))
        ));

        assertTrue(res.canAssignOthers());
        assertEquals(1, res.suggestions().size());
        assertEquals(memberId.toString(), res.suggestions().getFirst().assigneeId());
        assertEquals("2026-12-30", res.suggestions().getFirst().due());
    }

    @Test
    void applySkipsDuplicateAndReportsSuccess() {
        String keyDup = "chat:aaaaaaaaaaaaaaaaaaaaaaaa";
        String keyNew = "chat:bbbbbbbbbbbbbbbbbbbbbbbb";

        WorkspaceTask existing = WorkspaceTask.builder()
                .id(UUID.randomUUID())
                .workspaceId(workspaceId)
                .title("Task trùng")
                .createdById(ownerId)
                .createdByName("Owner User")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
        when(taskRepo.findByWorkspaceIdAndSourceKey(workspaceId, roomId + ":" + keyDup))
                .thenReturn(Optional.of(existing));
        when(taskRepo.findByWorkspaceIdAndSourceKey(workspaceId, roomId + ":" + keyNew))
                .thenReturn(Optional.empty());

        WorkspaceTaskDTO createdDto = WorkspaceTaskDTO.builder().id(UUID.randomUUID().toString()).title("Task mới").build();
        when(taskService.toDto(existing)).thenReturn(WorkspaceTaskDTO.builder().id(existing.getId().toString()).title("Task trùng").build());
        when(taskService.createTask(eq(workspaceId), any(CreateTaskRequest.class), eq("owner"), eq(roomId + ":" + keyNew)))
                .thenReturn(createdDto);

        ApplyChatTaskSuggestionsResponse res = service.applySuggestions(roomId, "owner", new ApplyChatTaskSuggestionsRequest(
                "req-1",
                false,
                List.of(
                        new ApplyChatTaskSuggestionsRequest.TaskItem(keyDup, "Task trùng", "", memberId.toString(), "", List.of("m1")),
                        new ApplyChatTaskSuggestionsRequest.TaskItem(keyNew, "Task mới", "Chi tiết", memberId.toString(), "2026-12-28", List.of("m2"))
                )
        ));

        assertEquals(1, res.createdCount());
        assertEquals(1, res.skippedDuplicateCount());
        assertEquals(0, res.failedCount());
        assertEquals("DUPLICATE", res.results().get(0).status());
        assertEquals("CREATED", res.results().get(1).status());
    }

    @Test
    void nonOwnerAutoAssignLeavesUnassignedInsteadOfFailing() {
        String keyNew = "chat:cccccccccccccccccccccccc";
        when(taskRepo.findByWorkspaceIdAndSourceKey(workspaceId, roomId + ":" + keyNew))
                .thenReturn(Optional.empty());
        when(taskService.createTask(eq(workspaceId), argThat(r -> r.getAssigneeId() == null), eq("member"), eq(roomId + ":" + keyNew)))
                .thenReturn(WorkspaceTaskDTO.builder().id(UUID.randomUUID().toString()).title("Task").build());

        ApplyChatTaskSuggestionsResponse res = service.applySuggestions(roomId, "member", new ApplyChatTaskSuggestionsRequest(
                "req-2",
                true,
                List.of(new ApplyChatTaskSuggestionsRequest.TaskItem(keyNew, "Task", "", ownerId.toString(), "", List.of("m1")))
        ));

        assertEquals(1, res.createdCount());
        assertEquals(0, res.failedCount());
        assertEquals("CREATED", res.results().getFirst().status());
    }
}
