package com.wisdom.wbs.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wisdom.wbs.dto.*;
import com.wisdom.wbs.dto.ApplyChatTaskSuggestionsResponse.ItemResult;
import com.wisdom.wbs.dto.ChatTaskSuggestionResponse.AssignableMember;
import com.wisdom.wbs.dto.ChatTaskSuggestionResponse.TaskSuggestion;
import com.wisdom.wbs.entity.*;
import com.wisdom.wbs.repository.RoomMemberRepository;
import com.wisdom.wbs.repository.UserRepository;
import com.wisdom.wbs.repository.WorkspaceMemberRepository;
import com.wisdom.wbs.repository.WorkspaceTaskRepository;
import com.wisdom.wbs.security.RoomPermissionService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Extracts actionable WBS task suggestions from client-decrypted room chat via Gemini
 * and creates/assigns them through the existing WorkspaceTaskService flow.
 * Never persists or logs plaintext chat messages.
 */
@Service
public class RoomChatTaskSuggestionService {
    private static final Duration TIMEOUT = Duration.ofSeconds(45);
    private static final int MAX_OUTPUT_TOKENS = 4096;
    private static final int MAX_APPLY_ITEMS = 30;

    private final RoomPermissionService roomPermissionService;
    private final DocumentAiService documentAiService;
    private final WorkspaceTaskService workspaceTaskService;
    private final WorkspaceTaskRepository workspaceTaskRepository;
    private final WorkspaceMemberRepository workspaceMemberRepository;
    private final RoomMemberRepository roomMemberRepository;
    private final UserRepository userRepository;
    private final ObjectMapper mapper;

    public RoomChatTaskSuggestionService(
            RoomPermissionService roomPermissionService,
            DocumentAiService documentAiService,
            WorkspaceTaskService workspaceTaskService,
            WorkspaceTaskRepository workspaceTaskRepository,
            WorkspaceMemberRepository workspaceMemberRepository,
            RoomMemberRepository roomMemberRepository,
            UserRepository userRepository,
            ObjectMapper mapper) {
        this.roomPermissionService = roomPermissionService;
        this.documentAiService = documentAiService;
        this.workspaceTaskService = workspaceTaskService;
        this.workspaceTaskRepository = workspaceTaskRepository;
        this.workspaceMemberRepository = workspaceMemberRepository;
        this.roomMemberRepository = roomMemberRepository;
        this.userRepository = userRepository;
        this.mapper = mapper;
    }

    public ChatTaskSuggestionResponse suggestTasks(UUID roomId, String username, ChatTaskSuggestionRequest request) {
        Room room = assertCanCreateTasksInRoom(roomId, username);
        UUID workspaceId = room.getProject().getWorkspace().getId();

        ChatSummaryRequest summaryReq = request == null
                ? null
                : new ChatSummaryRequest(request.limit(), request.consent(), request.messages());
        ChatSummaryPrompt.PreparedChat prepared = ChatSummaryPrompt.validateAndPrepare(summaryReq);

        WorkspaceMember callerMember = workspaceMemberRepository
                .findByWorkspace_IdAndUser_Username(workspaceId, username)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không phải thành viên workspace này."));
        boolean canAssignOthers = callerMember.getRole() == UserRole.OWNER;

        List<AssignableMember> validMembers = listValidAssignableMembers(roomId, workspaceId);

        String userData;
        try {
            userData = mapper.writeValueAsString(Map.of(
                    "task", "Trích xuất danh sách việc cần làm thực sự từ đoạn chat thành JSON gồm mảng tasks.",
                    "messages", prepared.messages()
            ));
        } catch (IOException e) {
            throw new DocumentAiService.Failure(HttpStatus.BAD_GATEWAY, "Không thể chuẩn bị dữ liệu gửi tới AI.");
        }

        String raw = documentAiService.callGemini(username, ChatTaskSuggestionPrompt.SYSTEM, userData, MAX_OUTPUT_TOKENS, TIMEOUT);
        try {
            List<TaskSuggestion> suggestions = ChatTaskSuggestionPrompt.parseAndValidateResponse(
                    roomId,
                    raw,
                    prepared.allowedSources(),
                    validMembers,
                    mapper
            );
            return new ChatTaskSuggestionResponse(
                    suggestions,
                    prepared.messages().size(),
                    canAssignOthers,
                    validMembers
            );
        } catch (IllegalArgumentException e) {
            throw new DocumentAiService.Failure(HttpStatus.UNPROCESSABLE_ENTITY, "Kết quả AI không hợp lệ. Vui lòng thử lại.");
        }
    }

    public ApplyChatTaskSuggestionsResponse applySuggestions(
            UUID roomId,
            String username,
            ApplyChatTaskSuggestionsRequest request) {
        Room room = assertCanCreateTasksInRoom(roomId, username);
        Project project = room.getProject();
        UUID workspaceId = project.getWorkspace().getId();

        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw new IllegalArgumentException("Chưa có task nào được chọn để tạo.");
        }
        if (request.items().size() > MAX_APPLY_ITEMS) {
            throw new IllegalArgumentException("Chỉ hỗ trợ tạo tối đa " + MAX_APPLY_ITEMS + " task mỗi lần.");
        }

        User creator = userRepository.findByUsername(username)
                .orElseGet(() -> userRepository.findByEmail(username)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)));
        WorkspaceMember callerMember = workspaceMemberRepository
                .findByIdWorkspaceIdAndIdUserId(workspaceId, creator.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không phải thành viên workspace này."));
        boolean canAssignOthers = callerMember.getRole() == UserRole.OWNER;
        boolean autoAssign = Boolean.TRUE.equals(request.autoAssign());

        Set<UUID> validAssigneeIds = listValidAssignableMembers(roomId, workspaceId).stream()
                .map(m -> UUID.fromString(m.id()))
                .collect(Collectors.toSet());

        List<ItemResult> results = new ArrayList<>();
        Set<String> seenKeysInBatch = new HashSet<>();
        int createdCount = 0;
        int duplicateCount = 0;
        int failedCount = 0;

        for (ApplyChatTaskSuggestionsRequest.TaskItem item : request.items()) {
            if (item == null) {
                failedCount++;
                results.add(new ItemResult("", "", "FAILED", "Dữ liệu task không hợp lệ.", null));
                continue;
            }
            String title = item.title() == null ? "" : item.title().strip();
            if (title.isEmpty()) {
                failedCount++;
                results.add(new ItemResult(
                        item.suggestionKey() != null ? item.suggestionKey() : "",
                        "",
                        "FAILED",
                        "Tên task không được để trống.",
                        null
                ));
                continue;
            }
            if (title.length() > ChatTaskSuggestionPrompt.MAX_TITLE_CHARS) {
                title = title.substring(0, ChatTaskSuggestionPrompt.MAX_TITLE_CHARS).strip();
            }

            String description = item.description() == null ? "" : item.description().strip();
            if (description.length() > ChatTaskSuggestionPrompt.MAX_DESC_CHARS) {
                description = description.substring(0, ChatTaskSuggestionPrompt.MAX_DESC_CHARS).strip();
            }

            String due = item.due() == null ? "" : item.due().strip();
            if (due.length() > ChatTaskSuggestionPrompt.MAX_DUE_CHARS) {
                due = due.substring(0, ChatTaskSuggestionPrompt.MAX_DUE_CHARS).strip();
            }

            String sourceKey = resolveSourceKey(roomId, item.suggestionKey(), title, item.sourceIds());
            if (!seenKeysInBatch.add(sourceKey)) {
                duplicateCount++;
                results.add(new ItemResult(sourceKey, title, "DUPLICATE", "Task trùng trong cùng yêu cầu, đã bỏ qua.", null));
                continue;
            }

            Optional<WorkspaceTask> existing = workspaceTaskRepository.findByWorkspaceIdAndSourceKey(workspaceId, sourceKey);
            if (existing.isPresent()) {
                duplicateCount++;
                results.add(new ItemResult(
                        sourceKey,
                        title,
                        "DUPLICATE",
                        "Task này đã được tạo trước đó, đã bỏ qua.",
                        workspaceTaskService.toDto(existing.get())
                ));
                continue;
            }

            UUID assigneeId = null;
            String note = "";
            if (item.assigneeId() != null && !item.assigneeId().isBlank()) {
                UUID parsedId;
                try {
                    parsedId = UUID.fromString(item.assigneeId().strip());
                } catch (IllegalArgumentException e) {
                    if (autoAssign) {
                        parsedId = null;
                        note = " (không xác định được người nhận hợp lệ, để chưa phân công)";
                    } else {
                        failedCount++;
                        results.add(new ItemResult(sourceKey, title, "FAILED", "ID người được giao không hợp lệ.", null));
                        continue;
                    }
                }

                if (parsedId != null) {
                    if (!validAssigneeIds.contains(parsedId)) {
                        if (autoAssign) {
                            note = " (người nhận không hợp lệ, để chưa phân công)";
                        } else {
                            failedCount++;
                            results.add(new ItemResult(sourceKey, title, "FAILED", "Người được giao không phải thành viên hợp lệ của workspace/room.", null));
                            continue;
                        }
                    } else if (!parsedId.equals(creator.getId()) && !canAssignOthers) {
                        if (autoAssign) {
                            note = " (bạn chỉ có thể tự nhận task, để chưa phân công)";
                        } else {
                            failedCount++;
                            results.add(new ItemResult(sourceKey, title, "FAILED", "Chỉ Owner mới có quyền giao task cho thành viên khác.", null));
                            continue;
                        }
                    } else {
                        assigneeId = parsedId;
                    }
                }
            }

            CreateTaskRequest createReq = new CreateTaskRequest();
            createReq.setTitle(title);
            createReq.setDescription(description.isEmpty() ? null : description);
            createReq.setProjectId(project.getId());
            createReq.setProject(project.getName());
            createReq.setAssigneeId(assigneeId);
            createReq.setDue(due.isEmpty() ? null : due);
            createReq.setPriority("NORMAL");

            try {
                WorkspaceTaskDTO created = workspaceTaskService.createTask(workspaceId, createReq, username, sourceKey);
                createdCount++;
                String msg = assigneeId != null
                        ? "Đã tạo và giao task thành công."
                        : "Đã tạo task thành công (chưa phân công)" + note + ".";
                results.add(new ItemResult(sourceKey, title, "CREATED", msg, created));
            } catch (DataIntegrityViolationException e) {
                duplicateCount++;
                WorkspaceTaskDTO dup = workspaceTaskRepository.findByWorkspaceIdAndSourceKey(workspaceId, sourceKey)
                        .map(workspaceTaskService::toDto)
                        .orElse(null);
                results.add(new ItemResult(sourceKey, title, "DUPLICATE", "Task này đã được tạo trước đó, đã bỏ qua.", dup));
            } catch (ResponseStatusException e) {
                failedCount++;
                results.add(new ItemResult(
                        sourceKey,
                        title,
                        "FAILED",
                        e.getReason() != null && !e.getReason().isBlank() ? e.getReason() : "Không thể tạo task.",
                        null
                ));
            } catch (Exception e) {
                failedCount++;
                results.add(new ItemResult(sourceKey, title, "FAILED", "Không thể tạo task. Vui lòng thử lại.", null));
            }
        }

        return new ApplyChatTaskSuggestionsResponse(results, createdCount, duplicateCount, failedCount);
    }

    private Room assertCanCreateTasksInRoom(UUID roomId, String username) {
        roomPermissionService.assertCanRead(roomId, username);
        Room room = roomPermissionService.getRoomOrThrow(roomId);
        if (room.getProject() == null || room.getProject().getWorkspace() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Room chưa gắn với project/workspace hợp lệ.");
        }
        UUID workspaceId = room.getProject().getWorkspace().getId();
        UUID projectId = room.getProject().getId();

        boolean canEditWorkspace = roomPermissionService.canEditWorkspace(workspaceId, username);
        boolean canEditProject = roomPermissionService.canEditProject(projectId, username);
        boolean canEditRoom = roomPermissionService.canEdit(roomId, username);
        if (!canEditWorkspace || !canEditProject || !canEditRoom) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Bạn không có quyền tạo/giao task trong project hoặc workspace này."
            );
        }
        return room;
    }

    private List<AssignableMember> listValidAssignableMembers(UUID roomId, UUID workspaceId) {
        Set<UUID> blockedUserIds = roomMemberRepository.findByIdRoomId(roomId).stream()
                .filter(RoomMember::isBlocked)
                .map(rm -> rm.getId().getUserId())
                .collect(Collectors.toSet());

        return workspaceMemberRepository.findByIdWorkspaceId(workspaceId).stream()
                .map(WorkspaceMember::getUser)
                .filter(Objects::nonNull)
                .filter(u -> !blockedUserIds.contains(u.getId()))
                .map(u -> new AssignableMember(
                        u.getId().toString(),
                        u.getUsername(),
                        u.getFullName() != null && !u.getFullName().isBlank() ? u.getFullName() : u.getUsername()
                ))
                .sorted(Comparator.comparing(AssignableMember::fullName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    private String resolveSourceKey(UUID roomId, String providedKey, String title, List<String> sourceIds) {
        if (providedKey != null && providedKey.startsWith("chat:") && providedKey.length() <= 80) {
            return roomId + ":" + providedKey.strip();
        }
        return roomId + ":" + ChatTaskSuggestionPrompt.buildSuggestionKey(roomId, title, sourceIds);
    }
}
