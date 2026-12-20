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
@RequestMapping("/api/v1/rooms/{roomId}/members")
@RequiredArgsConstructor
@Transactional
public class RoomMemberController {

    private final RoomPermissionService permissionService;
    private final RoomMemberRepository roomMemberRepository;
    private final WorkspaceMemberRepository workspaceMemberRepository;
    private final ProjectMemberRepository projectMemberRepository;
    private final UserRepository userRepository;
    private final RoomKeyEnvelopeRepository roomKeyEnvelopeRepository;
    private final SimpMessagingTemplate messagingTemplate;

    @GetMapping
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(@PathVariable UUID roomId, Authentication authentication) {
        permissionService.assertCanRead(roomId, authentication.getName());
        Room room = permissionService.getRoomOrThrow(roomId);
        UUID workspaceId = room.getProject().getWorkspace().getId();
        Map<UUID, RoomMember> explicit = new HashMap<>();
        roomMemberRepository.findByIdRoomId(roomId).forEach(member -> explicit.put(member.getUser().getId(), member));

        return workspaceMemberRepository.findByIdWorkspaceId(workspaceId).stream()
                .map(workspaceMember -> {
                    UUID userId = workspaceMember.getUser().getId();
                    RoomMember roomMember = explicit.get(userId);
                    if (roomMember != null && roomMember.isBlocked()) return null;
                    UserRole effectiveRole;
                    String source;
                    if (workspaceMember.getRole() == UserRole.OWNER) {
                        effectiveRole = UserRole.OWNER;
                        source = "WORKSPACE";
                    } else if (roomMember != null) {
                        effectiveRole = roomMember.getRole();
                        source = "ROOM";
                    } else {
                        ProjectMember projectMember = projectMemberRepository
                                .findByIdProjectIdAndIdUserId(room.getProject().getId(), userId)
                                .orElse(null);
                        if (projectMember == null) return null;
                        effectiveRole = projectMember.getRole();
                        source = "PROJECT";
                    }
                    return memberResponse(workspaceMember.getUser(), effectiveRole, source,
                            roomMember != null ? roomMember.getJoinedAt() : workspaceMember.getJoinedAt());
                })
                .filter(Objects::nonNull)
                .toList();
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> add(
            @PathVariable UUID roomId,
            @RequestBody Map<String, Object> body,
            Authentication authentication) {
        permissionService.assertCanManageMembers(roomId, authentication.getName());
        Room room = permissionService.getRoomOrThrow(roomId);
        UUID userId = parseUserId(body.get("userId"));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User does not exist."));
        WorkspaceMember workspaceMember = requireWorkspaceMember(room, userId);
        if (workspaceMember.getRole() == UserRole.OWNER) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Workspace owners inherit room access and cannot be changed at room scope.");
        }
        UserRole role = parseRole(body.get("role"));
        if (role == UserRole.OWNER && !canGrantOwner(roomId, authentication.getName())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only a workspace or project owner can grant room ownership.");
        }

        RoomMember member = roomMemberRepository.findByIdRoomIdAndIdUserId(roomId, userId)
                .orElseGet(() -> RoomMember.builder()
                        .id(new RoomMemberId(roomId, userId))
                        .room(room)
                        .user(user)
                        .build());
        if (!member.isBlocked() && "ROOM".equals(member.getSource())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "User already has room access.");
        }
        member.setBlocked(false);
        member.setRole(role);
        member.setSource("ROOM");
        RoomMember saved = roomMemberRepository.save(member);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(memberResponse(user, saved.getRole(), "ROOM", saved.getJoinedAt()));
    }

    @PatchMapping("/{userId}/role")
    public Map<String, Object> updateRole(
            @PathVariable UUID roomId,
            @PathVariable UUID userId,
            @RequestBody Map<String, Object> body,
            Authentication authentication) {
        permissionService.assertCanManageMembers(roomId, authentication.getName());
        Room room = permissionService.getRoomOrThrow(roomId);
        WorkspaceMember workspaceMember = requireWorkspaceMember(room, userId);
        if (workspaceMember.getRole() == UserRole.OWNER) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Workspace owners inherit room access and cannot be changed at room scope.");
        }
        RoomMember member = getOrCreate(room, userId);
        if (member.isBlocked()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User does not have room access.");
        }
        UserRole nextRole = parseRole(body.get("role"));
        if (nextRole == UserRole.OWNER && !canGrantOwner(roomId, authentication.getName())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only a workspace or project owner can grant room ownership.");
        }
        boolean isHigherOwner = canGrantOwner(roomId, authentication.getName());
        if (!isHigherOwner) {
            protectLastOwner(roomId, member, nextRole);
        }
        member.setRole(nextRole);
        member.setSource("ROOM");
        return memberResponse(member.getUser(), nextRole, "ROOM", member.getJoinedAt());
    }

    @DeleteMapping("/{userId}")
    public ResponseEntity<Void> kick(
            @PathVariable UUID roomId,
            @PathVariable UUID userId,
            Authentication authentication) {
        permissionService.assertCanManageMembers(roomId, authentication.getName());
        Room room = permissionService.getRoomOrThrow(roomId);
        requireWorkspaceMember(room, userId);
        RoomMember member = getOrCreate(room, userId);
        boolean isHigherOwner = canGrantOwner(roomId, authentication.getName());
        if (!isHigherOwner && member.getRole() == UserRole.OWNER && !member.isBlocked()
                && roomMemberRepository.countByIdRoomIdAndRoleAndBlockedFalse(roomId, UserRole.OWNER) <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Transfer room ownership before removing the last room owner.");
        }
        member.setBlocked(true);
        member.setSource("ROOM");
        roomMemberRepository.save(member);
        roomKeyEnvelopeRepository.deleteByIdRoomIdAndIdUserId(roomId, userId);
        notifyRevoked(member.getUser(), roomId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/me")
    public ResponseEntity<Void> leave(@PathVariable UUID roomId, Authentication authentication) {
        Room room = permissionService.getRoomOrThrow(roomId);
        User user = userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        WorkspaceMember workspaceMember = requireWorkspaceMember(room, user.getId());
        if (workspaceMember.getRole() == UserRole.OWNER) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Workspace owners cannot leave an inherited room membership.");
        }
        RoomMember member = getOrCreate(room, user.getId());
        if (!member.isBlocked() && member.getRole() == UserRole.OWNER
                && roomMemberRepository.countByIdRoomIdAndRoleAndBlockedFalse(roomId, UserRole.OWNER) <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Transfer room ownership before leaving as the last room owner.");
        }
        member.setBlocked(true);
        member.setSource("ROOM");
        roomMemberRepository.save(member);
        roomKeyEnvelopeRepository.deleteByIdRoomIdAndIdUserId(roomId, user.getId());
        notifyRevoked(user, roomId);
        return ResponseEntity.noContent().build();
    }

    private RoomMember getOrCreate(Room room, UUID userId) {
        return roomMemberRepository.findByIdRoomIdAndIdUserId(room.getId(), userId)
                .orElseGet(() -> {
                    User user = userRepository.findById(userId)
                            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User does not exist."));
                    UserRole inherited = projectMemberRepository
                            .findByIdProjectIdAndIdUserId(room.getProject().getId(), userId)
                            .map(ProjectMember::getRole)
                            .orElse(UserRole.MEMBER);
                    return RoomMember.builder()
                            .id(new RoomMemberId(room.getId(), userId))
                            .room(room)
                            .user(user)
                            .role(inherited)
                            .source("ROOM")
                            .joinedAt(ZonedDateTime.now())
                            .build();
                });
    }

    private WorkspaceMember requireWorkspaceMember(Room room, UUID userId) {
        UUID workspaceId = room.getProject().getWorkspace().getId();
        return workspaceMemberRepository.findByIdWorkspaceIdAndIdUserId(workspaceId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "User must belong to this workspace."));
    }

    private void protectLastOwner(UUID roomId, RoomMember member, UserRole nextRole) {
        if (member.getRole() == UserRole.OWNER && nextRole != UserRole.OWNER && !member.isBlocked()
                && roomMemberRepository.countByIdRoomIdAndRoleAndBlockedFalse(roomId, UserRole.OWNER) <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Transfer room ownership before changing the last owner's role.");
        }
    }

    private boolean canGrantOwner(UUID roomId, String username) {
        Room room = permissionService.getRoomOrThrow(roomId);
        boolean workspaceOwner = workspaceMemberRepository
                .findByWorkspace_IdAndUser_Username(room.getProject().getWorkspace().getId(), username)
                .map(member -> member.getRole() == UserRole.OWNER)
                .orElse(false);
        return workspaceOwner || projectMemberRepository
                .findByProject_IdAndUser_Username(room.getProject().getId(), username)
                .map(member -> member.getRole() == UserRole.OWNER)
                .orElse(false);
    }

    private void notifyRevoked(User user, UUID roomId) {
        messagingTemplate.convertAndSendToUser(user.getUsername(), "/queue/access-revoked",
                Map.of("scope", "room", "resourceId", roomId.toString()));
    }

    private UUID parseUserId(Object value) {
        try {
            return UUID.fromString(Objects.toString(value, ""));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid userId is required.");
        }
    }

    private UserRole parseRole(Object value) {
        try {
            return UserRole.valueOf(Objects.toString(value, "MEMBER").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Role must be OWNER, MEMBER or VIEWER.");
        }
    }

    private Map<String, Object> memberResponse(User user, UserRole role, String source, ZonedDateTime joinedAt) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("userId", user.getId());
        response.put("username", user.getUsername());
        response.put("email", user.getEmail());
        response.put("fullName", user.getFullName());
        response.put("avatarUrl", user.getAvatarUrl());
        response.put("role", role.name());
        response.put("source", source);
        response.put("joinedAt", joinedAt != null ? joinedAt.toString() : null);
        return response;
    }
}
