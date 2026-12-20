package com.wisdom.wbs.service;

import com.wisdom.wbs.dto.*;
import com.wisdom.wbs.entity.*;
import com.wisdom.wbs.repository.*;
import com.wisdom.wbs.security.RoomPermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.File;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WorkspaceService {

    private final RoomFileRepository roomFileRepository;
    private final RoomDocumentRepository roomDocumentRepository;
    private final RoomMessageRepository roomMessageRepository;
    private final MessageReactionRepository messageReactionRepository;
    private final RoomKeyEnvelopeRepository roomKeyEnvelopeRepository;
    private final WorkspaceTaskRepository workspaceTaskRepository;
    private final AppNotificationRepository appNotificationRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMemberRepository workspaceMemberRepository;
    private final UserRepository userRepository;
    private final ProjectRepository projectRepository;
    private final RoomRepository roomRepository;
    private final CanvasObjectRepository canvasObjectRepository;
    private final ProjectMemberRepository projectMemberRepository;
    private final RoomMemberRepository roomMemberRepository;
    private final RoomPermissionService roomPermissionService;

    // --- WORKSPACE ---
    @Transactional
    public WorkspaceResponse createWorkspace(WorkspaceRequest request, String username) {
        User owner = findUserByPrincipal(username);

        String slug = (request.getSlug() != null && !request.getSlug().isBlank())
                ? request.getSlug()
                : request.getName().toLowerCase().replaceAll("[^a-z0-9]", "-");

        if (workspaceRepository.existsBySlug(slug)) {
            slug = slug + "-" + System.currentTimeMillis() % 1000;
        }

        Workspace workspace = Workspace.builder()
                .name(request.getName())
                .slug(slug)
                .description(request.getDescription())
                .owner(owner)
                .build();

        workspaceRepository.save(workspace);

        WorkspaceMember member = WorkspaceMember.builder()
                .id(new WorkspaceMemberId(workspace.getId(), owner.getId()))
                .workspace(workspace)
                .user(owner)
                .role(UserRole.OWNER)
                .build();

        workspaceMemberRepository.save(member);

        return mapToWorkspaceResponse(workspace, UserRole.OWNER, username);
    }

    @Transactional(readOnly = true)
    public List<WorkspaceResponse> getUserWorkspaces(String username) {
        User user = findUserByPrincipal(username);

        List<Workspace> workspaces = workspaceRepository.findAllByUserId(user.getId());
        return workspaces.stream().map(w -> {
            UserRole role = workspaceMemberRepository.findByIdWorkspaceIdAndIdUserId(w.getId(), user.getId())
                    .map(WorkspaceMember::getRole)
                    .orElse(UserRole.MEMBER);
            return mapToWorkspaceResponse(w, role, username);
        }).toList();
    }

    @Transactional
    public void updateWorkspace(UUID id, String newName, String newDesc, String username) {
        Workspace ws = workspaceRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Workspace không tồn tại"));
        requireWorkspaceOwner(id, username);
        if (newName != null && !newName.isBlank()) ws.setName(newName);
        if (newDesc != null) ws.setDescription(newDesc);
        workspaceRepository.save(ws);
    }

    @Transactional
    public void deleteWorkspace(UUID id, String username) {
        requireWorkspaceOwner(id, username);
        List<Project> projects = projectRepository.findByWorkspaceId(id);
        List<Room> allRooms = roomRepository.findByProjectWorkspaceId(id);
        cleanupRooms(allRooms);

        roomDocumentRepository.deleteByWorkspaceId(id);
        workspaceTaskRepository.deleteByWorkspaceId(id);
        appNotificationRepository.deleteByWorkspaceId(id);

        if (!projects.isEmpty()) {
            List<UUID> projectIds = projects.stream().map(Project::getId).toList();
            projectMemberRepository.deleteByIdProjectIdIn(projectIds);
            projectRepository.deleteAll(projects);
            projectRepository.flush();
        }
        workspaceMemberRepository.deleteByWorkspaceId(id);
        workspaceRepository.deleteById(id);
    }

    // --- PROJECT ---
    @Transactional
    public ProjectResponse createProject(UUID workspaceId, ProjectRequest request, String username) {
        User user = findUserByPrincipal(username);
        Workspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Workspace không tồn tại"));

        WorkspaceMember wm = workspaceMemberRepository
                .findByIdWorkspaceIdAndIdUserId(workspaceId, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không thuộc workspace này"));
        if (wm.getRole() == UserRole.VIEWER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "VIEWER cannot create projects.");
        }

        Project project = Project.builder()
                .workspace(workspace)
                .name(request.getName())
                .description(request.getDescription())
                .createdBy(user)
                .build();

        projectRepository.save(project);

        // Nếu người tạo không phải OWNER thì tự động gán quyền truy cập Project này
        if (wm.getRole() != UserRole.OWNER) {
            projectMemberRepository.save(ProjectMember.builder()
                    .id(new ProjectMemberId(project.getId(), user.getId()))
                    .project(project)
                    .user(user)
                    .assignedAt(ZonedDateTime.now())
                    .build());
        }

        return mapToProjectResponse(project);
    }

    @Transactional(readOnly = true)
    public List<ProjectResponse> getProjectsByWorkspace(UUID workspaceId, String principalName) {
        User currentUser = findUserByPrincipal(principalName);
        WorkspaceMember wm = workspaceMemberRepository
                .findByIdWorkspaceIdAndIdUserId(workspaceId, currentUser.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không thuộc workspace này"));

        List<Project> projects = projectRepository.findByWorkspaceId(workspaceId);
        if (wm.getRole() != UserRole.OWNER) {
            projects = projects.stream()
                    .filter(p -> projectMemberRepository.existsByIdProjectIdAndIdUserId(p.getId(), currentUser.getId()))
                    .toList();
        }
        return projects.stream().map(this::mapToProjectResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<ProjectResponse> getProjectsByWorkspace(UUID workspaceId) {
        return projectRepository.findByWorkspaceId(workspaceId).stream()
                .map(this::mapToProjectResponse)
                .toList();
    }

    @Transactional
    public void updateProject(UUID id, String newName, String username) {
        Project p = projectRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Project không tồn tại"));
        requireProjectManager(p, username);
        if (newName != null && !newName.isBlank()) p.setName(newName);
        projectRepository.save(p);
    }

    @Transactional
    public void deleteProject(UUID id, String username) {
        Project project = projectRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Project không tồn tại"));
        requireProjectManager(project, username);
        List<Room> rooms = roomRepository.findByProjectId(id);
        cleanupRooms(rooms);
        roomDocumentRepository.deleteByProjectId(id);
        workspaceTaskRepository.deleteByProjectId(id);
        projectMemberRepository.deleteByIdProjectId(id);
        projectRepository.deleteById(id);
    }

    // --- ROOM ---
    @Transactional
    public RoomResponse createRoom(UUID projectId, RoomRequest request, String username) {
        User user = findUserByPrincipal(username);
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Project không tồn tại"));
        WorkspaceMember workspaceMember = workspaceMemberRepository
                .findByIdWorkspaceIdAndIdUserId(project.getWorkspace().getId(), user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không thuộc workspace này"));
        ProjectMember projectMember = projectMemberRepository
                .findByIdProjectIdAndIdUserId(projectId, user.getId()).orElse(null);
        if (workspaceMember.getRole() == UserRole.VIEWER
                || (workspaceMember.getRole() != UserRole.OWNER
                && (projectMember == null || projectMember.getRole() == UserRole.VIEWER))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have permission to create rooms in this project.");
        }

        Room room = Room.builder()
                .project(project)
                .name(request.getName())
                .description(request.getDescription())
                .createdBy(user)
                .build();

        roomRepository.save(room);
        roomMemberRepository.save(RoomMember.builder()
                .id(new RoomMemberId(room.getId(), user.getId()))
                .room(room)
                .user(user)
                .role(UserRole.OWNER)
                .source("ROOM")
                .build());
        for (ProjectMember member : projectMemberRepository.findByIdProjectId(projectId)) {
            if (member.getUser().getId().equals(user.getId())) continue;
            roomMemberRepository.save(RoomMember.builder()
                    .id(new RoomMemberId(room.getId(), member.getUser().getId()))
                    .room(room)
                    .user(member.getUser())
                    .role(member.getRole())
                    .source("PROJECT")
                    .build());
        }

        return mapToRoomResponse(room);
    }

    @Transactional(readOnly = true)
    public List<RoomResponse> getRoomsByProject(UUID projectId, String principalName) {
        User currentUser = findUserByPrincipal(principalName);
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Project không tồn tại"));

        UUID workspaceId = project.getWorkspace().getId();
        WorkspaceMember wm = workspaceMemberRepository
                .findByIdWorkspaceIdAndIdUserId(workspaceId, currentUser.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không thuộc workspace này"));

        if (wm.getRole() != UserRole.OWNER
                && !projectMemberRepository.existsByIdProjectIdAndIdUserId(projectId, currentUser.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không còn quyền truy cập Project này");
        }

        return roomRepository.findByProjectId(projectId).stream()
                .map(this::mapToRoomResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<RoomResponse> getRoomsByProject(UUID projectId) {
        List<Room> rooms = roomRepository.findByProjectId(projectId);
        return rooms.stream().map(this::mapToRoomResponse).toList();
    }

    @Transactional
    public void updateRoom(UUID id, String newName, String username) {
        Room r = roomRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Room không tồn tại"));
        if (!roomPermissionService.canManageMembers(id, username)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Room owner permission is required.");
        }
        if (newName != null && !newName.isBlank()) r.setName(newName);
        roomRepository.save(r);
    }

    @Transactional
    public void deleteRoom(UUID id, String username) {
        Room room = roomRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Room không tồn tại"));
        if (!roomPermissionService.canManageMembers(id, username)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Room owner permission is required.");
        }
        cleanupRooms(List.of(room));
    }

    private void cleanupRooms(List<Room> rooms) {
        if (rooms == null || rooms.isEmpty()) {
            return;
        }
        List<UUID> roomIds = rooms.stream().map(Room::getId).toList();

        // 1. Delete reactions and messages (clearing replyTo self-reference first)
        List<UUID> messageIds = roomMessageRepository.findIdsByRoomIdIn(roomIds);
        if (!messageIds.isEmpty()) {
            messageReactionRepository.deleteByIdMessageIdIn(messageIds);
        }
        roomMessageRepository.clearReplyToByRoomIdIn(roomIds);
        roomMessageRepository.deleteByRoomIdIn(roomIds);

        // 2. Delete room E2EE key envelopes and memberships
        roomKeyEnvelopeRepository.deleteByIdRoomIdIn(roomIds);
        roomMemberRepository.deleteByIdRoomIdIn(roomIds);

        // 3. Delete room documents
        roomDocumentRepository.deleteByRoomIdIn(roomIds);

        // 4. Delete physical files and room_files records
        List<RoomFile> files = roomFileRepository.findByRoomIdInOrderByCreatedAtDesc(roomIds);
        for (RoomFile file : files) {
            if (file.getFileUrl() != null) {
                String storedName = file.getFileUrl().substring(file.getFileUrl().lastIndexOf('/') + 1);
                File physicalFile = new File(System.getProperty("user.dir") + File.separator + "uploads", storedName);
                if (physicalFile.exists()) {
                    physicalFile.delete();
                }
            }
        }
        roomFileRepository.deleteByRoomIdIn(roomIds);

        // 5. Delete canvas objects and finally the rooms
        canvasObjectRepository.deleteByRoomIdIn(roomIds);
        roomRepository.deleteAllById(roomIds);
        roomRepository.flush();
    }

    // --- MEMBERSHIP ---
    @Transactional
    public void addMemberToWorkspace(UUID workspaceId, String targetUsernameOrEmail, UserRole role) {
        Workspace workspace = workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Workspace không tồn tại"));

        User targetUser = userRepository.findByUsername(targetUsernameOrEmail)
                .orElseGet(() -> userRepository.findByEmail(targetUsernameOrEmail)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Người dùng không tồn tại: " + targetUsernameOrEmail)));

        if (workspaceMemberRepository.existsByIdWorkspaceIdAndIdUserId(workspaceId, targetUser.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Người dùng đã là thành viên của Workspace này");
        }

        WorkspaceMember member = WorkspaceMember.builder()
                .id(new WorkspaceMemberId(workspaceId, targetUser.getId()))
                .workspace(workspace)
                .user(targetUser)
                .role(role != null ? role : UserRole.MEMBER)
                .build();

        workspaceMemberRepository.save(member);
    }

    @Transactional(readOnly = true)
    public List<WorkspaceMemberResponse> getWorkspaceMembers(UUID workspaceId) {
        List<WorkspaceMember> members = workspaceMemberRepository.findByIdWorkspaceId(workspaceId);
        return members.stream().map(m -> WorkspaceMemberResponse.builder()
                .userId(m.getUser().getId())
                .username(m.getUser().getUsername())
                .fullName(m.getUser().getFullName())
                .email(m.getUser().getEmail())
                .avatarUrl(m.getUser().getAvatarUrl())
                .role(m.getRole())
                .build()
        ).toList();
    }

    // --- HELPERS ---
    private User findUserByPrincipal(String principalName) {
        return userRepository.findByUsername(principalName)
                .orElseGet(() -> userRepository.findByEmail(principalName)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không xác thực được người dùng")));
    }

    private void requireWorkspaceOwner(UUID workspaceId, String username) {
        User user = findUserByPrincipal(username);
        WorkspaceMember member = workspaceMemberRepository
                .findByIdWorkspaceIdAndIdUserId(workspaceId, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not a workspace member."));
        if (member.getRole() != UserRole.OWNER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Workspace owner permission is required.");
        }
    }

    private void requireProjectManager(Project project, String username) {
        User user = findUserByPrincipal(username);
        WorkspaceMember workspaceMember = workspaceMemberRepository
                .findByIdWorkspaceIdAndIdUserId(project.getWorkspace().getId(), user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not a workspace member."));
        boolean projectOwner = projectMemberRepository.findByIdProjectIdAndIdUserId(project.getId(), user.getId())
                .map(member -> member.getRole() == UserRole.OWNER)
                .orElse(false);
        if (workspaceMember.getRole() != UserRole.OWNER && !projectOwner) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Project owner permission is required.");
        }
    }

    // --- MAPPER HELPERS ---
    private WorkspaceResponse mapToWorkspaceResponse(Workspace w, UserRole role, String principalName) {
        List<ProjectResponse> projectResponses = getProjectsByWorkspace(w.getId(), principalName);

        return WorkspaceResponse.builder()
                .id(w.getId())
                .name(w.getName())
                .slug(w.getSlug())
                .description(w.getDescription())
                .ownerId(w.getOwner().getId())
                .ownerName(w.getOwner().getFullName())
                .currentUserRole(role)
                .projects(projectResponses)
                .createdAt(w.getCreatedAt())
                .build();
    }

    private ProjectResponse mapToProjectResponse(Project p) {
        List<RoomResponse> roomResponses = getRoomsByProject(p.getId());

        return ProjectResponse.builder()
                .id(p.getId())
                .workspaceId(p.getWorkspace() != null ? p.getWorkspace().getId() : null)
                .name(p.getName())
                .description(p.getDescription())
                .createdById(p.getCreatedBy() != null ? p.getCreatedBy().getId() : null)
                .createdByName(p.getCreatedBy() != null ? p.getCreatedBy().getFullName() : null)
                .rooms(roomResponses)
                .createdAt(p.getCreatedAt())
                .build();
    }

    private RoomResponse mapToRoomResponse(Room room) {
        return RoomResponse.builder()
                .id(room.getId())
                .projectId(room.getProject() != null ? room.getProject().getId() : null)
                .name(room.getName())
                .description(room.getDescription())
                .createdById(room.getCreatedBy() != null ? room.getCreatedBy().getId() : null)
                .createdByName(room.getCreatedBy() != null ? room.getCreatedBy().getFullName() : null)
                .createdAt(room.getCreatedAt())
                .build();
    }
}