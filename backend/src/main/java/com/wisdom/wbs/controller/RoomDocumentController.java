package com.wisdom.wbs.controller;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.wisdom.wbs.dto.DocumentUpdateDTO;
import com.wisdom.wbs.entity.RoomDocument;
import com.wisdom.wbs.repository.RoomDocumentRepository;
import com.wisdom.wbs.repository.RoomRepository;
import com.wisdom.wbs.repository.ProjectRepository;
import com.wisdom.wbs.security.RoomPermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class RoomDocumentController {

    private final RoomDocumentRepository documentRepository;
    private final RoomRepository roomRepository;
    private final ProjectRepository projectRepository;
    private final RoomPermissionService permissionService;
    private final SimpMessagingTemplate messagingTemplate;
    private final ObjectMapper objectMapper;

    @GetMapping("/workspaces/{workspaceId}/documents")
    public List getDocuments(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) UUID roomId,
            Authentication auth) {
        permissionService.assertCanReadWorkspace(workspaceId, auth.getName());
        if (roomId != null) {
            permissionService.assertCanRead(roomId, auth.getName());
            requireRoomWorkspace(roomId, workspaceId);
        }
        List<RoomDocument> docs = (roomId != null)
                ? documentRepository.findByWorkspaceIdAndRoomIdOrderByUpdatedAtDesc(workspaceId, roomId)
                : documentRepository.findByWorkspaceIdOrderByUpdatedAtDesc(workspaceId);
        return docs.stream()
                .filter(doc -> doc.getRoomId() != null
                        ? permissionService.canRead(doc.getRoomId(), auth.getName())
                        : doc.getProjectId() != null
                        ? permissionService.canReadProject(doc.getProjectId(), auth.getName())
                        : permissionService.canReadWorkspace(doc.getWorkspaceId(), auth.getName()))
                .map(this::toResponse).toList();
    }

    @PostMapping("/workspaces/{workspaceId}/documents")
    public Map<String, Object> createDocument(
            @PathVariable UUID workspaceId,
            @RequestBody DocumentUpdateDTO dto,
            Authentication auth) throws Exception {
        assertCanEditDocument(workspaceId, dto.getProjectId(), dto.getRoomId(), auth.getName());
        RoomDocument doc = RoomDocument.builder()
                .workspaceId(workspaceId)
                .projectId(dto.getProjectId())
                .roomId(dto.getRoomId())
                .title(dto.getTitle() != null ? dto.getTitle() : "Untitled")
                .description(dto.getDescription() != null ? dto.getDescription() : "")
                .author(auth != null ? auth.getName() : "Member")
                .blocksJson(objectMapper.writeValueAsString(
                        dto.getBlocks() != null ? dto.getBlocks() : List.of()))
                .updatedAt(Instant.now())
                .build();
        return toResponse(documentRepository.save(doc));
    }

    @PutMapping("/documents/{documentId}")
    public ResponseEntity updateDocument(
            @PathVariable UUID documentId,
            @RequestBody DocumentUpdateDTO dto,
            Authentication auth) throws Exception {
        RoomDocument doc = getDocument(documentId);
        assertCanEditDocument(doc.getWorkspaceId(), doc.getProjectId(), doc.getRoomId(), auth.getName());
        if (dto.getTitle() != null) doc.setTitle(dto.getTitle());
        if (dto.getDescription() != null) doc.setDescription(dto.getDescription());
        if (dto.getBlocks() != null) doc.setBlocksJson(objectMapper.writeValueAsString(dto.getBlocks()));
        doc.setUpdatedAt(Instant.now());
        return ResponseEntity.ok(toResponse(documentRepository.save(doc)));
    }

    @DeleteMapping("/documents/{documentId}")
    public ResponseEntity<Void> deleteDocument(@PathVariable UUID documentId, Authentication auth) {
        RoomDocument doc = getDocument(documentId);
        assertCanEditDocument(doc.getWorkspaceId(), doc.getProjectId(), doc.getRoomId(), auth.getName());
        documentRepository.delete(doc);
        return ResponseEntity.noContent().build();
    }

    @MessageMapping("/doc.{documentId}.update")
    public void broadcastDocumentUpdate(
            @DestinationVariable UUID documentId,
            @Payload DocumentUpdateDTO payload,
            java.security.Principal principal) {
        if (principal == null) throw new org.springframework.security.access.AccessDeniedException("Authentication is required.");
        RoomDocument doc = getDocument(documentId);
        assertCanEditDocument(doc.getWorkspaceId(), doc.getProjectId(), doc.getRoomId(), principal.getName());
        messagingTemplate.convertAndSend("/topic/doc." + documentId, payload);
    }

    private RoomDocument getDocument(UUID documentId) {
        return documentRepository.findById(documentId)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Document does not exist."));
    }

    private void assertCanEditDocument(UUID workspaceId, UUID projectId, UUID roomId, String username) {
        permissionService.assertCanEditWorkspace(workspaceId, username);
        if (roomId != null) {
            permissionService.assertCanEdit(roomId, username);
            requireRoomWorkspace(roomId, workspaceId);
        } else if (projectId != null) {
            requireProjectWorkspace(projectId, workspaceId);
            permissionService.assertCanEditProject(projectId, username);
        }
    }

    private void requireRoomWorkspace(UUID roomId, UUID workspaceId) {
        boolean belongsToWorkspace = roomRepository.findById(roomId)
                .map(room -> room.getProject().getWorkspace().getId().equals(workspaceId))
                .orElse(false);
        if (!belongsToWorkspace) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND, "Room does not exist in this workspace.");
        }
    }

    private void requireProjectWorkspace(UUID projectId, UUID workspaceId) {
        boolean belongsToWorkspace = projectRepository.findById(projectId)
                .map(project -> project.getWorkspace().getId().equals(workspaceId))
                .orElse(false);
        if (!belongsToWorkspace) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND, "Project does not exist in this workspace.");
        }
    }

    private Map<String, Object> toResponse(RoomDocument doc) {
        List blocks = List.of();
        try {
            if (doc.getBlocksJson() != null) {
                blocks = objectMapper.readValue(doc.getBlocksJson(), new TypeReference<>() {});
            }
        } catch (Exception ignored) {}

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("id", doc.getId());
        res.put("workspaceId", doc.getWorkspaceId());
        res.put("projectId", doc.getProjectId());
        res.put("roomId", doc.getRoomId());
        res.put("title", doc.getTitle());
        res.put("description", doc.getDescription() != null ? doc.getDescription() : "");
        res.put("author", doc.getAuthor() != null ? doc.getAuthor() : "Member");
        res.put("blocks", blocks);
        res.put("updatedAt", doc.getUpdatedAt() != null ? doc.getUpdatedAt().toString() : Instant.now().toString());
        return res;
    }
}