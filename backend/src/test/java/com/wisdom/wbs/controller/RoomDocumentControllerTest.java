package com.wisdom.wbs.controller;

import com.wisdom.wbs.dto.DocumentUpdateDTO;
import com.wisdom.wbs.entity.RoomDocument;
import com.wisdom.wbs.repository.ProjectRepository;
import com.wisdom.wbs.repository.RoomDocumentRepository;
import com.wisdom.wbs.repository.RoomRepository;
import com.wisdom.wbs.security.RoomPermissionService;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RoomDocumentControllerTest {

    private final RoomDocumentRepository documentRepository = mock(RoomDocumentRepository.class);
    private final RoomRepository roomRepository = mock(RoomRepository.class);
    private final ProjectRepository projectRepository = mock(ProjectRepository.class);
    private final RoomPermissionService permissionService = mock(RoomPermissionService.class);
    private final SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final RoomDocumentController controller = new RoomDocumentController(
            documentRepository,
            roomRepository,
            projectRepository,
            permissionService,
            messagingTemplate,
            objectMapper
    );

    private Authentication auth(String username) {
        Authentication authentication = mock(Authentication.class);
        when(authentication.getName()).thenReturn(username);
        return authentication;
    }

    @Test
    void getDocumentsInRoomUsesDirectWorkspaceExistenceCheckWithoutLazyProxy() {
        UUID workspaceId = UUID.randomUUID();
        UUID roomId = UUID.randomUUID();
        UUID docId = UUID.randomUUID();
        RoomDocument saved = RoomDocument.builder()
                .id(docId)
                .workspaceId(workspaceId)
                .roomId(roomId)
                .title("Design Spec")
                .description("Persisted spec")
                .author("tri")
                .blocksJson("[]")
                .updatedAt(Instant.now())
                .build();

        when(roomRepository.existsByIdAndProjectWorkspaceId(roomId, workspaceId)).thenReturn(true);
        when(permissionService.canRead(roomId, "tri")).thenReturn(true);
        when(documentRepository.findByWorkspaceIdAndRoomIdOrderByUpdatedAtDesc(workspaceId, roomId))
                .thenReturn(List.of(saved));

        List<?> result = controller.getDocuments(workspaceId, roomId, auth("tri"));

        assertEquals(1, result.size());
        verify(roomRepository).existsByIdAndProjectWorkspaceId(roomId, workspaceId);
        verify(roomRepository, never()).findById(any());
        verify(permissionService).assertCanReadWorkspace(workspaceId, "tri");
        verify(permissionService).assertCanRead(roomId, "tri");
    }

    @Test
    void getDocumentsRejectsRoomFromAnotherWorkspace() {
        UUID workspaceId = UUID.randomUUID();
        UUID otherRoomId = UUID.randomUUID();
        when(roomRepository.existsByIdAndProjectWorkspaceId(otherRoomId, workspaceId)).thenReturn(false);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> controller.getDocuments(workspaceId, otherRoomId, auth("tri")));

        assertEquals(404, ex.getStatusCode().value());
        verify(documentRepository, never()).findByWorkspaceIdAndRoomIdOrderByUpdatedAtDesc(any(), any());
    }

    @Test
    void createAndReloadDocumentInRoomPersistsWithoutLazyProxy() throws Exception {
        UUID workspaceId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID roomId = UUID.randomUUID();
        List<RoomDocument> store = new ArrayList<>();

        when(roomRepository.existsByIdAndProjectWorkspaceId(roomId, workspaceId)).thenReturn(true);
        when(permissionService.canRead(roomId, "tri")).thenReturn(true);
        when(documentRepository.save(any(RoomDocument.class))).thenAnswer(inv -> {
            RoomDocument d = inv.getArgument(0);
            d.setId(UUID.randomUUID());
            store.add(d);
            return d;
        });
        when(documentRepository.findByWorkspaceIdAndRoomIdOrderByUpdatedAtDesc(workspaceId, roomId))
                .thenAnswer(inv -> List.copyOf(store));

        DocumentUpdateDTO dto = new DocumentUpdateDTO();
        dto.setTitle("Sprint Notes");
        dto.setDescription("Room notes");
        dto.setProjectId(projectId);
        dto.setRoomId(roomId);
        dto.setBlocks(List.of());

        Map<String, Object> created = controller.createDocument(workspaceId, dto, auth("tri"));
        assertEquals("Sprint Notes", created.get("title"));
        assertEquals(roomId, created.get("roomId"));

        // Simulate reload
        List<?> reloaded = controller.getDocuments(workspaceId, roomId, auth("tri"));
        assertEquals(1, reloaded.size());
        verify(roomRepository, times(2)).existsByIdAndProjectWorkspaceId(roomId, workspaceId);
        verify(roomRepository, never()).findById(any());
    }

    @Test
    void updateAndDeleteDocumentCheckWorkspaceOwnershipWithoutLazyProxy() throws Exception {
        UUID workspaceId = UUID.randomUUID();
        UUID roomId = UUID.randomUUID();
        UUID docId = UUID.randomUUID();
        RoomDocument existing = RoomDocument.builder()
                .id(docId)
                .workspaceId(workspaceId)
                .roomId(roomId)
                .title("Old")
                .description("")
                .author("tri")
                .blocksJson("[]")
                .updatedAt(Instant.now())
                .build();

        when(documentRepository.findById(docId)).thenReturn(Optional.of(existing));
        when(roomRepository.existsByIdAndProjectWorkspaceId(roomId, workspaceId)).thenReturn(true);
        when(documentRepository.save(any(RoomDocument.class))).thenAnswer(inv -> inv.getArgument(0));

        DocumentUpdateDTO dto = new DocumentUpdateDTO();
        dto.setTitle("Updated");

        controller.updateDocument(docId, dto, auth("tri"));
        assertEquals("Updated", existing.getTitle());

        controller.deleteDocument(docId, auth("tri"));
        verify(documentRepository).delete(existing);
        verify(roomRepository, times(2)).existsByIdAndProjectWorkspaceId(roomId, workspaceId);
        verify(roomRepository, never()).findById(any());
    }

    @Test
    void createProjectLevelDocumentChecksProjectWorkspaceWithoutLazyProxy() throws Exception {
        UUID workspaceId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();

        when(projectRepository.existsByIdAndWorkspaceId(projectId, workspaceId)).thenReturn(true);
        when(documentRepository.save(any(RoomDocument.class))).thenAnswer(inv -> {
            RoomDocument d = inv.getArgument(0);
            d.setId(UUID.randomUUID());
            return d;
        });

        DocumentUpdateDTO dto = new DocumentUpdateDTO();
        dto.setTitle("Project Brief");
        dto.setProjectId(projectId);
        dto.setBlocks(List.of());

        Map<String, Object> created = controller.createDocument(workspaceId, dto, auth("tri"));
        assertEquals("Project Brief", created.get("title"));
        verify(projectRepository).existsByIdAndWorkspaceId(projectId, workspaceId);
        verify(projectRepository, never()).findById(any());
        verify(permissionService).assertCanEditProject(projectId, "tri");
    }
}
