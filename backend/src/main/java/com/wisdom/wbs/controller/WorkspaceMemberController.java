package com.wisdom.wbs.controller;

import com.wisdom.wbs.entity.*;
import com.wisdom.wbs.repository.*;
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
@RequestMapping("/api/v1/workspaces/{workspaceId}/members")
@RequiredArgsConstructor
@Transactional
public class WorkspaceMemberController {

    private final WorkspaceRepository workspaceRepository;
    private final ProjectRepository projectRepository;
    private final RoomRepository roomRepository;
    private final WorkspaceMemberRepository memberRepository;
    private final ProjectMemberRepository projectMemberRepository;
    private final RoomMemberRepository roomMemberRepository;
    private final RoomKeyEnvelopeRepository roomKeyEnvelopeRepository;
    private final UserRepository userRepository;
    private final SimpMessagingTemplate messagingTemplate;

    @GetMapping
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listMembers(@PathVariable UUID workspaceId, Authentication auth) {
        requireMember(workspaceId, auth.getName());
        return memberRepository.findByIdWorkspaceId(workspaceId).stream()
                .map(this::toMemberResponse)
                .toList();
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> inviteMember(
            @PathVariable UUID workspaceId,
            @RequestBody Map<String, Object> body,
            Authentication auth) {
        requireOwner(workspaceId, auth.getName());
        String identifier = Optional.ofNullable(body.get("email"))
                .or(() -> Optional.ofNullable(body.get("usernameOrEmail")))
                .or(() -> Optional.ofNullable(body.get("username")))
                .or(() -> Optional.ofNullable(body.get("identifier")))
                .map(Object::toString)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email or username is required."));

        UserRole role = parseRole(body.get("role"), UserRole.MEMBER);
        if (role == UserRole.OWNER) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Transfer ownership by changing an existing member's role.");
        }

        User targetUser = (identifier.contains("@")
                ? userRepository.findByEmail(identifier)
                : userRepository.findByUsername(identifier).or(() -> userRepository.findByEmail(identifier)))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User does not exist."));
        if (memberRepository.existsByIdWorkspaceIdAndIdUserId(workspaceId, targetUser.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "User is already a workspace member.");
        }

        Workspace workspace = getWorkspace(workspaceId);
        WorkspaceMember saved = memberRepository.save(WorkspaceMember.builder()
                .id(new WorkspaceMemberId(workspaceId, targetUser.getId()))
                .workspace(workspace)
                .user(targetUser)
                .role(role)
                .joinedAt(ZonedDateTime.now())
                .build());
        return ResponseEntity.status(HttpStatus.CREATED).body(toMemberResponse(saved));
    }

    @PatchMapping("/{userId}/role")
    public Map<String, Object> updateRole(
            @PathVariable UUID workspaceId,
            @PathVariable UUID userId,
            @RequestBody Map<String, Object> body,
            Authentication auth) {
        requireOwner(workspaceId, auth.getName());
        WorkspaceMember actor = requireMember(workspaceId, auth.getName());
        if (actor.getUser().getId().equals(userId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use ownership transfer before changing your own role.");
        }
        WorkspaceMember target = memberRepository.findByIdWorkspaceIdAndIdUserId(workspaceId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Member does not exist."));
        UserRole previousRole = target.getRole();
        UserRole newRole = parseRole(body.get("role"), null);
        Workspace workspace = getWorkspace(workspaceId);
        if (previousRole == UserRole.OWNER && newRole != UserRole.OWNER
                && memberRepository.countByIdWorkspaceIdAndRole(workspaceId, UserRole.OWNER) <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Transfer ownership before changing the last owner's role.");
        }
        target.setRole(newRole);
        WorkspaceMember saved = memberRepository.save(target);
        if (newRole == UserRole.OWNER) workspace.setOwner(target.getUser());
        else if (previousRole == UserRole.OWNER && workspace.getOwner().getId().equals(target.getUser().getId())) {
            transferWorkspaceOwner(workspaceId, target.getUser().getId());
        }
        notifyUser(target.getUser(), "access-changed", "workspace", workspaceId);
        return toMemberResponse(saved);
    }

    @DeleteMapping("/{userId}")
    public ResponseEntity<Void> kick(
            @PathVariable UUID workspaceId,
            @PathVariable UUID userId,
            Authentication auth) {
        requireOwner(workspaceId, auth.getName());
        WorkspaceMember target = memberRepository.findByIdWorkspaceIdAndIdUserId(workspaceId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Member does not exist."));
        removeMemberRecord(workspaceId, target);
        notifyUser(target.getUser(), "access-revoked", "workspace", workspaceId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/me")
    public ResponseEntity<Void> leave(@PathVariable UUID workspaceId, Authentication auth) {
        WorkspaceMember target = requireMember(workspaceId, auth.getName());
        removeMemberRecord(workspaceId, target);
        notifyUser(target.getUser(), "access-revoked", "workspace", workspaceId);
        return ResponseEntity.noContent().build();
    }

    private void removeMemberRecord(UUID workspaceId, WorkspaceMember target) {
        if (target.getRole() == UserRole.OWNER
                && memberRepository.countByIdWorkspaceIdAndRole(workspaceId, UserRole.OWNER) <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Transfer ownership before removing the last owner.");
        }
        UUID userId = target.getUser().getId();
        if (target.getRole() == UserRole.OWNER
                && getWorkspace(workspaceId).getOwner() != null
                && getWorkspace(workspaceId).getOwner().getId().equals(userId)) {
            transferWorkspaceOwner(workspaceId, userId);
        }
        List<UUID> projectIds = projectRepository.findByWorkspaceId(workspaceId).stream()
                .map(Project::getId)
                .toList();
        List<UUID> roomIds = roomRepository.findByProjectWorkspaceId(workspaceId).stream()
                .map(Room::getId)
                .toList();
        projectMemberRepository.deleteAll(projectMemberRepository.findByIdUserId(userId).stream()
                .filter(member -> projectIds.contains(member.getProject().getId()))
                .toList());
        roomMemberRepository.deleteAll(roomMemberRepository.findByIdUserId(userId).stream()
                .filter(member -> roomIds.contains(member.getRoom().getId()))
                .toList());
        roomKeyEnvelopeRepository.deleteAll(roomKeyEnvelopeRepository.findByIdUserId(userId).stream()
                .filter(envelope -> roomIds.contains(envelope.getId().getRoomId()))
                .toList());
        memberRepository.delete(target);
    }

    private void transferWorkspaceOwner(UUID workspaceId, UUID leavingOwnerId) {
        WorkspaceMember replacement = memberRepository.findByIdWorkspaceId(workspaceId).stream()
                .filter(member -> !member.getUser().getId().equals(leavingOwnerId))
                .filter(member -> member.getRole() == UserRole.OWNER)
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "A workspace must retain at least one owner."));
        getWorkspace(workspaceId).setOwner(replacement.getUser());
    }

    private Workspace getWorkspace(UUID workspaceId) {
        return workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Workspace does not exist."));
    }

    private WorkspaceMember requireMember(UUID workspaceId, String principalName) {
        User user = userRepository.findByUsername(principalName)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        return memberRepository.findByIdWorkspaceIdAndIdUserId(workspaceId, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not a workspace member."));
    }

    private WorkspaceMember requireOwner(UUID workspaceId, String principalName) {
        WorkspaceMember member = requireMember(workspaceId, principalName);
        if (member.getRole() != UserRole.OWNER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Workspace owner permission is required.");
        }
        return member;
    }

    private UserRole parseRole(Object value, UserRole fallback) {
        try {
            if (value == null && fallback != null) return fallback;
            return UserRole.valueOf(Objects.toString(value, "").trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Role must be OWNER, MEMBER or VIEWER.");
        }
    }

    private void notifyUser(User user, String event, String scope, UUID id) {
        messagingTemplate.convertAndSendToUser(user.getUsername(), "/queue/access-revoked",
                Map.of("event", event, "scope", scope, "resourceId", id.toString()));
    }

    private Map<String, Object> toMemberResponse(WorkspaceMember member) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("userId", member.getUser().getId());
        map.put("username", member.getUser().getUsername());
        map.put("email", member.getUser().getEmail());
        map.put("fullName", member.getUser().getFullName());
        map.put("avatarUrl", member.getUser().getAvatarUrl());
        map.put("role", member.getRole().name());
        map.put("joinedAt", member.getJoinedAt() != null ? member.getJoinedAt().toString() : null);
        return map;
    }
}
