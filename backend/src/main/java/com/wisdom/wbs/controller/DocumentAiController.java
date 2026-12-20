package com.wisdom.wbs.controller;

import com.wisdom.wbs.dto.DocumentAiRequest;
import com.wisdom.wbs.entity.UserRole;
import com.wisdom.wbs.repository.ProjectMemberRepository;
import com.wisdom.wbs.repository.RoomDocumentRepository;
import com.wisdom.wbs.repository.WorkspaceMemberRepository;
import com.wisdom.wbs.service.DocumentAiService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/documents")
public class DocumentAiController {
    private final RoomDocumentRepository documents;
    private final WorkspaceMemberRepository workspaceMembers;
    private final ProjectMemberRepository projectMembers;
    private final DocumentAiService ai;

    public DocumentAiController(RoomDocumentRepository documents,
                                WorkspaceMemberRepository workspaceMembers,
                                ProjectMemberRepository projectMembers,
                                DocumentAiService ai) {
        this.documents = documents;
        this.workspaceMembers = workspaceMembers;
        this.projectMembers = projectMembers;
        this.ai = ai;
    }

    @PostMapping("/{documentId}/ai")
    public ResponseEntity<Map<String, String>> generate(
            @PathVariable UUID documentId,
            @RequestBody DocumentAiRequest request,
            Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "Sign in to use AI."));
        }
        var document = documents.findById(documentId).orElse(null);
        String username = authentication.getName();
        // The document ID determines the workspace; never trust a client-supplied workspace or role.
        if (document == null || workspaceMembers.findByWorkspace_IdAndUser_Username(document.getWorkspaceId(), username)
                .filter(member -> member.getRole() == UserRole.OWNER || member.getRole() == UserRole.MEMBER).isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Document is unavailable or you do not have edit access."));
        }
        if (document.getProjectId() != null && projectMembers
                .findByProject_IdAndUser_Username(document.getProjectId(), username)
                .filter(member -> member.getRole() == UserRole.VIEWER).isPresent()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Project viewers cannot use editing AI."));
        }
        String result = ai.generate(username, request);
        return ResponseEntity.ok(Map.of("text", result));
    }

    @ExceptionHandler(DocumentAiService.Failure.class)
    public ResponseEntity<Map<String, String>> handleAiFailure(DocumentAiService.Failure failure) {
        return ResponseEntity.status(failure.status()).body(Map.of("message", failure.getMessage()));
    }
}
