package com.wisdom.wbs.controller;

import com.wisdom.wbs.entity.*;
import com.wisdom.wbs.repository.*;
import com.wisdom.wbs.security.RoomPermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.ZonedDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/members")
@RequiredArgsConstructor
@Transactional
public class ProjectMemberController {

    private final ProjectRepository projectRepository;
    private final ProjectMemberRepository projectMemberRepository;
    private final WorkspaceMemberRepository workspaceMemberRepository;
    private final RoomRepository roomRepository;
    private final RoomMemberRepository roomMemberRepository;
    private final RoomKeyEnvelopeRepository roomKeyEnvelopeRepository;
    private final UserRepository userRepository;
    private final SimpMessagingTemplate messagingTemplate;

    // 1. Lấy danh sách thành viên được phân công vào Project
    @GetMapping
    @Transactional(readOnly = true)
    public List listProjectMembers(
            @PathVariable UUID projectId,
            Authentication auth) {
        Project project = getProjectOrThrow(projectId);
        requireProjectAccess(project, auth.getName());

        return projectMemberRepository.findByIdProjectId(projectId).stream()
                .map(this::toMemberResponse)
                .toList();
    }

    // 2. Phân công thành viên vào Project kèm role (MEMBER hoặc VIEWER)
    @PostMapping
    public ResponseEntity assignMember(
            @PathVariable UUID projectId,
            @RequestBody Map<String, Object> body,
            Authentication auth) {
        Project project = getProjectOrThrow(projectId);
        requireProjectManager(project, auth.getName());

        User targetUser = resolveTargetUser(body);
        UUID workspaceId = project.getWorkspace().getId();

        if (!workspaceMemberRepository.existsByIdWorkspaceIdAndIdUserId(workspaceId, targetUser.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Thành viên phải thuộc Workspace trước khi phân công vào Project"
            );
        }

        UserRole role = parseRole(body.get("role"));
        if (role == UserRole.OWNER && !isWorkspaceOwner(project.getWorkspace().getId(), auth.getName())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only workspace owners can grant project ownership.");
        }

        ProjectMember member = projectMemberRepository
                .findByIdProjectIdAndIdUserId(projectId, targetUser.getId())
                .orElseGet(() -> ProjectMember.builder()
                        .id(new ProjectMemberId(projectId, targetUser.getId()))
                        .project(project)
                        .user(targetUser)
                        .assignedAt(ZonedDateTime.now())
                        .build());

        member.setRole(role);
        ProjectMember saved = projectMemberRepository.save(member);
        syncInheritedRoomMemberships(project, saved);
        notifyUser(targetUser, "access-changed", "project", projectId);
        return ResponseEntity.status(HttpStatus.CREATED).body(toMemberResponse(saved));
    }

    // 3. Chuyển đổi vai trò của thành viên trong Project (MEMBER <-> VIEWER)
    @PatchMapping("/{userId}/role")
    public Map<String, Object> updateProjectMemberRole(
            @PathVariable UUID projectId,
            @PathVariable UUID userId,
            @RequestBody Map<String, Object> body,
            Authentication auth) {
        Project project = getProjectOrThrow(projectId);
        requireProjectManager(project, auth.getName());
        if (userId.equals(getCurrentUser(auth.getName()).getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use the project leave endpoint for your own membership.");
        }

        ProjectMember target = projectMemberRepository
                .findByIdProjectIdAndIdUserId(projectId, userId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Thành viên chưa được phân công vào Project này"
                ));

        UserRole newRole = parseRole(body.get("role"));
        if (newRole == UserRole.OWNER && !isWorkspaceOwner(project.getWorkspace().getId(), auth.getName())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only workspace owners can grant project ownership.");
        }
        if (target.getRole() == UserRole.OWNER && newRole != UserRole.OWNER
                && projectMemberRepository.countByIdProjectIdAndRole(projectId, UserRole.OWNER) <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Transfer project ownership before changing the last owner's role.");
        }
        target.setRole(newRole);
        ProjectMember saved = projectMemberRepository.save(target);
        syncInheritedRoomMemberships(project, saved);
        notifyUser(target.getUser(), "access-changed", "project", projectId);
        return toMemberResponse(saved);
    }

    // 4. Hủy phân công thành viên khỏi Project
    @DeleteMapping("/{userId}")
    public ResponseEntity<Void> unassignMember(
            @PathVariable UUID projectId,
            @PathVariable UUID userId,
            Authentication auth) {
        Project project = getProjectOrThrow(projectId);
        requireProjectManager(project, auth.getName());

        ProjectMember target = projectMemberRepository
                .findByIdProjectIdAndIdUserId(projectId, userId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Thành viên chưa được phân công vào Project này"
                ));

        if (target.getRole() == UserRole.OWNER
                && projectMemberRepository.countByIdProjectIdAndRole(projectId, UserRole.OWNER) <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Transfer project ownership before removing the last owner.");
        }

        removeInheritedRoomMemberships(project, target.getUser().getId());
        projectMemberRepository.delete(target);
        notifyUser(target.getUser(), "access-changed", "project", projectId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/me")
    public ResponseEntity<Void> leaveProject(@PathVariable UUID projectId, Authentication auth) {
        Project project = getProjectOrThrow(projectId);
        User user = getCurrentUser(auth.getName());
        ProjectMember target = projectMemberRepository.findByIdProjectIdAndIdUserId(projectId, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "You are not assigned to this project."));
        if (target.getRole() == UserRole.OWNER
                && projectMemberRepository.countByIdProjectIdAndRole(projectId, UserRole.OWNER) <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Transfer project ownership before leaving as the last owner.");
        }
        removeInheritedRoomMemberships(project, user.getId());
        projectMemberRepository.delete(target);
        notifyUser(user, "access-revoked", "project", projectId);
        return ResponseEntity.noContent().build();
    }

    // --- Helpers ---
    private Project getProjectOrThrow(UUID projectId) {
        return projectRepository.findById(projectId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Project không tồn tại"));
    }

    private User getCurrentUser(String principalName) {
        return userRepository.findByUsername(principalName)
                .orElseGet(() -> userRepository.findByEmail(principalName)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)));
    }

    private void requireProjectAccess(Project project, String principalName) {
        User user = getCurrentUser(principalName);
        UUID workspaceId = project.getWorkspace().getId();

        WorkspaceMember wsMember = workspaceMemberRepository
                .findByIdWorkspaceIdAndIdUserId(workspaceId, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không thuộc workspace này"));

        if (wsMember.getRole() != UserRole.OWNER
                && !projectMemberRepository.existsByIdProjectIdAndIdUserId(project.getId(), user.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn chưa được phân công vào Project này");
        }
    }

    private boolean isWorkspaceOwner(UUID workspaceId, String principalName) {
        User user = getCurrentUser(principalName);
        return workspaceMemberRepository
                .findByIdWorkspaceIdAndIdUserId(workspaceId, user.getId())
                .map(member -> member.getRole() == UserRole.OWNER)
                .orElse(false);
    }

    private void requireProjectManager(Project project, String principalName) {
        User user = getCurrentUser(principalName);
        WorkspaceMember workspaceMember = workspaceMemberRepository
                .findByIdWorkspaceIdAndIdUserId(project.getWorkspace().getId(), user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not a workspace member."));
        boolean isProjectOwner = projectMemberRepository
                .findByIdProjectIdAndIdUserId(project.getId(), user.getId())
                .map(member -> member.getRole() == UserRole.OWNER)
                .orElse(false);
        if (workspaceMember.getRole() != UserRole.OWNER && !isProjectOwner) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Project owner permission is required.");
        }
    }

    private User resolveTargetUser(Map<String, Object> body) {
        Object rawUserId = body.get("userId");
        if (rawUserId != null && !rawUserId.toString().isBlank()) {
            try {
                UUID uid = UUID.fromString(rawUserId.toString().trim());
                return userRepository.findById(uid)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy người dùng"));
            } catch (IllegalArgumentException ignored) {
            }
        }

        String email = Optional.ofNullable(body.get("email"))
                .map(Object::toString)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cần cung cấp userId hoặc email"));

        return userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy email: " + email));
    }

    private UserRole parseRole(Object rawRole) {
        try {
            return UserRole.valueOf(Objects.toString(rawRole, "MEMBER").trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Role must be OWNER, MEMBER or VIEWER.");
        }
    }

    private void syncInheritedRoomMemberships(Project project, ProjectMember member) {
        roomRepository.findByProjectId(project.getId()).forEach(room -> {
            RoomMemberId id = new RoomMemberId(room.getId(), member.getUser().getId());
            RoomMember roomMember = roomMemberRepository.findById(id).orElseGet(() -> RoomMember.builder()
                    .id(id).room(room).user(member.getUser()).source("PROJECT").build());
            if ("PROJECT".equals(roomMember.getSource())) {
                roomMember.setRole(member.getRole());
                roomMember.setBlocked(false);
                roomMemberRepository.save(roomMember);
            }
        });
    }

    private void removeInheritedRoomMemberships(Project project, UUID userId) {
        List<UUID> roomIds = roomRepository.findByProjectId(project.getId()).stream().map(Room::getId).toList();
        roomMemberRepository.deleteAll(roomMemberRepository.findByIdUserId(userId).stream()
                .filter(member -> roomIds.contains(member.getRoom().getId()))
                .filter(member -> "PROJECT".equals(member.getSource()))
                .toList());
        roomKeyEnvelopeRepository.deleteAll(roomKeyEnvelopeRepository.findByIdUserId(userId).stream()
                .filter(envelope -> roomIds.contains(envelope.getId().getRoomId()))
                .toList());
    }

    private void notifyUser(User user, String event, String scope, UUID id) {
        messagingTemplate.convertAndSendToUser(user.getUsername(), "/queue/access-revoked",
                Map.of("event", event, "scope", scope, "resourceId", id.toString()));
    }

    private Map<String, Object> toMemberResponse(ProjectMember m) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("userId", m.getUser().getId());
        map.put("email", m.getUser().getEmail());
        map.put("fullName", m.getUser().getFullName());
        map.put("avatarUrl", m.getUser().getAvatarUrl());
        map.put("role", m.getRole().name());
        map.put("assignedAt", m.getAssignedAt() != null ? m.getAssignedAt().toString() : null);
        return map;
    }
}