package com.wisdom.wbs.controller;

import com.wisdom.wbs.dto.CompleteTaskRequest;
import com.wisdom.wbs.dto.CreateTaskRequest;
import com.wisdom.wbs.dto.WorkspaceTaskDTO;
import com.wisdom.wbs.service.WorkspaceTaskService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class WorkspaceTaskController {

    private final WorkspaceTaskService taskService;

    @GetMapping("/api/v1/workspaces/{workspaceId}/tasks")
    public List<WorkspaceTaskDTO> list(@PathVariable UUID workspaceId, Authentication auth) {
        return taskService.listTasks(workspaceId, auth.getName());
    }

    @PostMapping("/api/v1/workspaces/{workspaceId}/tasks")
    public ResponseEntity<WorkspaceTaskDTO> create(
            @PathVariable UUID workspaceId,
            @RequestBody CreateTaskRequest request,
            Authentication auth) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(taskService.createTask(workspaceId, request, auth.getName()));
    }

    @PostMapping("/api/v1/tasks/{taskId}/complete")
    public WorkspaceTaskDTO complete(
            @PathVariable UUID taskId,
            @RequestBody(required = false) CompleteTaskRequest request,
            Authentication auth) {
        return taskService.completeTask(taskId, request, auth.getName());
    }

    @PostMapping("/api/v1/tasks/{taskId}/reopen")
    public WorkspaceTaskDTO reopen(@PathVariable UUID taskId, Authentication auth) {
        return taskService.reopenTask(taskId, auth.getName());
    }

    @DeleteMapping("/api/v1/tasks/{taskId}")
    public ResponseEntity<Void> delete(@PathVariable UUID taskId, Authentication auth) {
        taskService.deleteTask(taskId, auth.getName());
        return ResponseEntity.noContent().build();
    }
}
