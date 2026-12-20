package com.wisdom.wbs.service;

import com.wisdom.wbs.dto.CompleteTaskRequest;
import com.wisdom.wbs.dto.CreateTaskRequest;
import com.wisdom.wbs.dto.WorkspaceTaskDTO;
import com.wisdom.wbs.entity.AppNotification;
import com.wisdom.wbs.entity.User;
import com.wisdom.wbs.entity.UserRole;
import com.wisdom.wbs.entity.WorkspaceMember;
import com.wisdom.wbs.entity.WorkspaceTask;
import com.wisdom.wbs.repository.UserRepository;
import com.wisdom.wbs.repository.WorkspaceMemberRepository;
import com.wisdom.wbs.repository.WorkspaceTaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional
public class WorkspaceTaskService {

    private final WorkspaceTaskRepository taskRepository;
    private final WorkspaceMemberRepository workspaceMemberRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;

    @Transactional(readOnly = true)
    public List<WorkspaceTaskDTO> listTasks(UUID workspaceId, String principal) {
        User user = resolveUser(principal);
        WorkspaceMember member = requireWorkspaceMember(workspaceId, user.getId());
        List<WorkspaceTask> tasks;
        if (member.getRole() == UserRole.OWNER) {
            tasks = taskRepository.findByWorkspaceIdOrderByCreatedAtDesc(workspaceId);
        } else {
            tasks = taskRepository
                    .findByWorkspaceIdAndAssigneeIdOrWorkspaceIdAndCreatedByIdOrderByCreatedAtDesc(
                            workspaceId, user.getId(), workspaceId, user.getId()
                    );
        }
        return tasks.stream().map(this::toDto).toList();
    }

    public WorkspaceTaskDTO createTask(UUID workspaceId, CreateTaskRequest req, String principal) {
        return createTask(workspaceId, req, principal, null);
    }

    public WorkspaceTaskDTO createTask(UUID workspaceId, CreateTaskRequest req, String principal, String sourceKey) {
        User creator = resolveUser(principal);
        WorkspaceMember creatorMember = requireWorkspaceMember(workspaceId, creator.getId());

        String title = req.getTitle() == null ? "" : req.getTitle().trim();
        if (title.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tiêu đề công việc không được để trống.");
        }

        User assignee = null;
        if (req.getAssigneeId() != null) {
            if (!req.getAssigneeId().equals(creator.getId()) && creatorMember.getRole() != UserRole.OWNER) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Chỉ Owner mới có quyền giao task cho thành viên khác.");
            }
            WorkspaceMember assigneeMember = workspaceMemberRepository
                    .findByIdWorkspaceIdAndIdUserId(workspaceId, req.getAssigneeId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Người được giao không thuộc workspace này."));
            assignee = assigneeMember.getUser();
        }

        String normalizedSourceKey = sourceKey != null && !sourceKey.isBlank() ? sourceKey.trim() : null;
        String creatorName = displayName(creator);
        String priority = "IMPORTANT".equalsIgnoreCase(req.getPriority()) ? "IMPORTANT" : "NORMAL";
        Instant now = Instant.now();

        WorkspaceTask saved = taskRepository.save(WorkspaceTask.builder()
                .workspaceId(workspaceId)
                .projectId(req.getProjectId())
                .projectName(req.getProject() != null ? req.getProject().trim() : null)
                .title(title)
                .description(req.getDescription() != null ? req.getDescription().trim() : null)
                .assigneeId(assignee != null ? assignee.getId() : null)
                .assigneeName(assignee != null ? displayName(assignee) : null)
                .createdById(creator.getId())
                .createdByName(creatorName)
                .dueDate(req.getDue() != null && !req.getDue().isBlank() ? req.getDue().trim() : "No due date")
                .priority(priority)
                .status("OPEN")
                .sourceKey(normalizedSourceKey)
                .createdAt(now)
                .updatedAt(now)
                .build());

        if (assignee != null && !assignee.getId().equals(creator.getId())) {
            String duePart = (saved.getDueDate() != null && !"No due date".equals(saved.getDueDate()))
                    ? " · Hạn: " + saved.getDueDate()
                    : "";
            String descPart = (saved.getDescription() != null && !saved.getDescription().isBlank())
                    ? " — " + saved.getDescription()
                    : "";
            notificationService.createAndPush(AppNotification.builder()
                    .workspaceId(workspaceId)
                    .recipientId(assignee.getId())
                    .senderId(creator.getId())
                    .senderName(creatorName)
                    .type("TASK_ASSIGNED")
                    .priority(priority)
                    .title("Bạn được giao task mới: " + saved.getTitle())
                    .detail(creatorName + " đã giao công việc cho bạn" + duePart + descPart)
                    .path("/tasks")
                    .relatedTaskId(saved.getId())
                    .read(false)
                    .createdAt(now)
                    .build(), assignee.getUsername());
        }

        return toDto(saved);
    }

    public WorkspaceTaskDTO completeTask(UUID taskId, CompleteTaskRequest req, String principal) {
        User actor = resolveUser(principal);
        WorkspaceTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Công việc không tồn tại."));
        WorkspaceMember actorMember = requireWorkspaceMember(task.getWorkspaceId(), actor.getId());

        boolean allowed = actorMember.getRole() == UserRole.OWNER
                || actor.getId().equals(task.getAssigneeId())
                || actor.getId().equals(task.getCreatedById());
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Không có quyền hoàn thành công việc này.");
        }

        String note = req != null && req.getCompletionNote() != null ? req.getCompletionNote().trim() : "";
        Instant now = Instant.now();
        task.setStatus("COMPLETED");
        task.setCompletionNote(note.isEmpty() ? null : note);
        task.setCompletedAt(now);
        task.setUpdatedAt(now);
        WorkspaceTask saved = taskRepository.save(task);

        // Gửi báo cáo hoàn thành task cho người giao task và tất cả OWNER của workspace (không gửi trùng chính actor)
        String actorName = displayName(actor);
        Map<UUID, String> notifyTargets = new LinkedHashMap<>();

        if (!task.getCreatedById().equals(actor.getId())) {
            userRepository.findById(task.getCreatedById())
                    .ifPresent(u -> notifyTargets.put(u.getId(), u.getUsername()));
        }
        workspaceMemberRepository.findByIdWorkspaceId(task.getWorkspaceId()).stream()
                .filter(m -> m.getRole() == UserRole.OWNER && m.getUser() != null)
                .filter(m -> !m.getUser().getId().equals(actor.getId()))
                .forEach(m -> notifyTargets.putIfAbsent(m.getUser().getId(), m.getUser().getUsername()));

        String detail = actorName + " đã báo cáo hoàn thành task \"" + saved.getTitle() + "\""
                + (note.isEmpty() ? "." : ". Ghi chú: " + note);

        notifyTargets.forEach((recipientId, recipientUsername) ->
                notificationService.createAndPush(AppNotification.builder()
                        .workspaceId(task.getWorkspaceId())
                        .recipientId(recipientId)
                        .senderId(actor.getId())
                        .senderName(actorName)
                        .type("TASK_COMPLETED")
                        .priority("IMPORTANT")
                        .title("Báo cáo hoàn thành task: " + saved.getTitle())
                        .detail(detail)
                        .path("/tasks")
                        .relatedTaskId(saved.getId())
                        .read(false)
                        .createdAt(now)
                        .build(), recipientUsername)
        );

        return toDto(saved);
    }

    public WorkspaceTaskDTO reopenTask(UUID taskId, String principal) {
        User actor = resolveUser(principal);
        WorkspaceTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Công việc không tồn tại."));
        WorkspaceMember actorMember = requireWorkspaceMember(task.getWorkspaceId(), actor.getId());

        boolean allowed = actorMember.getRole() == UserRole.OWNER
                || actor.getId().equals(task.getAssigneeId())
                || actor.getId().equals(task.getCreatedById());
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Không có quyền mở lại công việc này.");
        }

        task.setStatus("OPEN");
        task.setCompletedAt(null);
        task.setUpdatedAt(Instant.now());
        return toDto(taskRepository.save(task));
    }

    public void deleteTask(UUID taskId, String principal) {
        User actor = resolveUser(principal);
        WorkspaceTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Công việc không tồn tại."));
        WorkspaceMember actorMember = requireWorkspaceMember(task.getWorkspaceId(), actor.getId());

        boolean allowed = actorMember.getRole() == UserRole.OWNER
                || actor.getId().equals(task.getCreatedById());
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Chỉ người tạo hoặc Owner mới có quyền xóa task.");
        }
        taskRepository.delete(task);
    }

    public WorkspaceTaskDTO toDto(WorkspaceTask t) {
        return WorkspaceTaskDTO.builder()
                .id(t.getId().toString())
                .workspaceId(t.getWorkspaceId().toString())
                .projectId(t.getProjectId() != null ? t.getProjectId().toString() : null)
                .project(t.getProjectName() != null ? t.getProjectName() : "")
                .title(t.getTitle())
                .description(t.getDescription())
                .assigneeId(t.getAssigneeId() != null ? t.getAssigneeId().toString() : null)
                .assigneeName(t.getAssigneeName())
                .createdById(t.getCreatedById().toString())
                .createdByName(t.getCreatedByName())
                .due(t.getDueDate() != null ? t.getDueDate() : "No due date")
                .priority(t.getPriority())
                .done("COMPLETED".equals(t.getStatus()))
                .status(t.getStatus())
                .completionNote(t.getCompletionNote())
                .completedAt(t.getCompletedAt() != null ? t.getCompletedAt().toString() : null)
                .createdAt(t.getCreatedAt().toString())
                .build();
    }

    private String displayName(User user) {
        return user.getFullName() != null && !user.getFullName().isBlank()
                ? user.getFullName()
                : user.getUsername();
    }

    private WorkspaceMember requireWorkspaceMember(UUID workspaceId, UUID userId) {
        return workspaceMemberRepository.findByIdWorkspaceIdAndIdUserId(workspaceId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không phải thành viên của workspace này."));
    }

    private User resolveUser(String principal) {
        return userRepository.findByUsername(principal)
                .orElseGet(() -> userRepository.findByEmail(principal)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)));
    }
}
