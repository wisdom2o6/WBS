import type { Notification, Task } from "../types/workspace";

const API_BASE = (
  (import.meta.env.VITE_API_URL as string | undefined) ||
  "http://localhost:8080"
).replace(/\/$/, "");

function getAuthToken(): string {
  return (
    localStorage.getItem("accessToken") ||
    sessionStorage.getItem("accessToken") ||
    localStorage.getItem("token") ||
    sessionStorage.getItem("token") ||
    ""
  );
}

async function apiRequest<T = unknown>(
  path: string,
  options: RequestInit = {},
): Promise<T> {
  const token = getAuthToken();
  const res = await fetch(`${API_BASE}${path}`, {
    ...options,
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(options.headers || {}),
    },
  });
  if (!res.ok) {
    let msg = `Lỗi ${res.status}`;
    try {
      const data = await res.json();
      msg = data?.message || data?.error || msg;
    } catch {
      // ignore empty body
    }
    throw new Error(msg);
  }
  if (res.status === 204) return undefined as T;
  return res.json();
}

export const notificationService = {
  list: (workspaceId: string) =>
    apiRequest<Notification[]>(`/api/v1/workspaces/${workspaceId}/notifications`),

  sendAnnouncement: (
    workspaceId: string,
    payload: {
      title: string;
      detail: string;
      target: "ALL" | "USER";
      priority: "NORMAL" | "IMPORTANT";
      recipientIds?: string[];
    },
  ) =>
    apiRequest<Notification[]>(
      `/api/v1/workspaces/${workspaceId}/notifications/announcements`,
      {
        method: "POST",
        body: JSON.stringify(payload),
      },
    ),

  markRead: (notificationId: string, read: boolean) =>
    apiRequest<Notification>(`/api/v1/notifications/${notificationId}/read`, {
      method: "PATCH",
      body: JSON.stringify({ read }),
    }),

  markAllRead: (workspaceId: string) =>
    apiRequest<void>(`/api/v1/workspaces/${workspaceId}/notifications/read-all`, {
      method: "POST",
    }),

  remove: (notificationId: string) =>
    apiRequest<void>(`/api/v1/notifications/${notificationId}`, {
      method: "DELETE",
    }),
};

export const taskService = {
  list: (workspaceId: string) =>
    apiRequest<Task[]>(`/api/v1/workspaces/${workspaceId}/tasks`),

  create: (
    workspaceId: string,
    payload: {
      title: string;
      description?: string;
      projectId?: string;
      project?: string;
      assigneeId?: string;
      due?: string;
      priority: "NORMAL" | "IMPORTANT";
    },
  ) =>
    apiRequest<Task>(`/api/v1/workspaces/${workspaceId}/tasks`, {
      method: "POST",
      body: JSON.stringify(payload),
    }),

  complete: (taskId: string, completionNote?: string) =>
    apiRequest<Task>(`/api/v1/tasks/${taskId}/complete`, {
      method: "POST",
      body: JSON.stringify({ completionNote: completionNote || "" }),
    }),

  reopen: (taskId: string) =>
    apiRequest<Task>(`/api/v1/tasks/${taskId}/reopen`, {
      method: "POST",
    }),

  remove: (taskId: string) =>
    apiRequest<void>(`/api/v1/tasks/${taskId}`, {
      method: "DELETE",
    }),
};
