package com.wisdom.wbs.controller;

import com.wisdom.wbs.dto.*;
import com.wisdom.wbs.entity.UserRole;
import com.wisdom.wbs.service.CanvasPersistenceService;
import com.wisdom.wbs.service.WorkspaceService;
import com.wisdom.wbs.security.RoomPermissionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class WorkspaceController {

    private final WorkspaceService workspaceService;
    private final CanvasPersistenceService canvasPersistenceService;
    private final RoomPermissionService roomPermissionService;

    // WORKSPACES
    @PostMapping("/workspaces")
    public ResponseEntity<WorkspaceResponse> createWorkspace(
            @Valid @RequestBody WorkspaceRequest request,
            @AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(workspaceService.createWorkspace(request, userDetails.getUsername()));
    }

    @GetMapping("/workspaces")
    public ResponseEntity<List<WorkspaceResponse>> getUserWorkspaces(@AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(workspaceService.getUserWorkspaces(userDetails.getUsername()));
    }

    // PROJECTS
    @PostMapping("/workspaces/{workspaceId}/projects")
    public ResponseEntity<ProjectResponse> createProject(
            @PathVariable UUID workspaceId,
            @Valid @RequestBody ProjectRequest request,
            @AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(workspaceService.createProject(workspaceId, request, userDetails.getUsername()));
    }

    @GetMapping("/workspaces/{workspaceId}/projects")
    public ResponseEntity<List<ProjectResponse>> getProjects(
            @PathVariable UUID workspaceId,
            @AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(
                workspaceService.getProjectsByWorkspace(workspaceId, userDetails.getUsername())
        );
    }

    // ROOMS
    @PostMapping("/projects/{projectId}/rooms")
    public ResponseEntity<RoomResponse> createRoom(
            @PathVariable UUID projectId,
            @Valid @RequestBody RoomRequest request,
            @AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(workspaceService.createRoom(projectId, request, userDetails.getUsername()));
    }

    @GetMapping("/projects/{projectId}/rooms")
    public ResponseEntity<List<RoomResponse>> getRooms(
            @PathVariable UUID projectId,
            @AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(
                workspaceService.getRoomsByProject(projectId, userDetails.getUsername())
        );
    }

    @GetMapping("/rooms/{roomId}/canvas")
    public ResponseEntity<List<Object>> getRoomCanvas(@PathVariable UUID roomId, Authentication authentication) {
        roomPermissionService.assertCanRead(roomId, authentication.getName());
        return ResponseEntity.ok(canvasPersistenceService.getRoomCanvasShapes(roomId));
    }

    // UPDATE Workspace
    @PutMapping("/workspaces/{id}")
    public ResponseEntity<?> updateWorkspace(@PathVariable UUID id, @RequestBody Map<String, String> body,
                                             Authentication authentication) {
        workspaceService.updateWorkspace(id, body.get("name"), body.get("description"), authentication.getName());
        return ResponseEntity.ok(Map.of("message", "Cập nhật Workspace thành công"));
    }

    // DELETE Workspace
    @DeleteMapping("/workspaces/{id}")
    public ResponseEntity<?> deleteWorkspace(@PathVariable UUID id, Authentication authentication) {
        workspaceService.deleteWorkspace(id, authentication.getName());
        return ResponseEntity.ok(Map.of("message", "Xóa Workspace thành công"));
    }

    // UPDATE Project
    @PutMapping("/projects/{id}")
    public ResponseEntity<?> updateProject(@PathVariable UUID id, @RequestBody Map<String, String> body,
                                           Authentication authentication) {
        workspaceService.updateProject(id, body.get("name"), authentication.getName());
        return ResponseEntity.ok(Map.of("message", "Cập nhật Project thành công"));
    }

    // DELETE Project
    @DeleteMapping("/projects/{id}")
    public ResponseEntity<?> deleteProject(@PathVariable UUID id, Authentication authentication) {
        workspaceService.deleteProject(id, authentication.getName());
        return ResponseEntity.ok(Map.of("message", "Xóa Project thành công"));
    }

    // UPDATE Room
    @PutMapping("/rooms/{id}")
    public ResponseEntity<?> updateRoom(@PathVariable UUID id, @RequestBody Map<String, String> body,
                                        Authentication authentication) {
        workspaceService.updateRoom(id, body.get("name"), authentication.getName());
        return ResponseEntity.ok(Map.of("message", "Cập nhật Room thành công"));
    }

    // DELETE Room
    @DeleteMapping("/rooms/{id}")
    public ResponseEntity<?> deleteRoom(@PathVariable UUID id, Authentication authentication) {
        workspaceService.deleteRoom(id, authentication.getName());
        return ResponseEntity.ok(Map.of("message", "Xóa Room thành công"));
    }

}