import type { Task } from "../types/workspace";
import type {
  ChatSummaryLimit,
  ChatSummaryMessageInput,
  ChatSummarySourceRef,
} from "./chatSummary";

export interface AssignableMember {
  id: string;
  username: string;
  fullName: string;
}

export interface ChatTaskSuggestion {
  suggestionKey: string;
  title: string;
  description: string;
  assigneeNameHint: string;
  assigneeId: string | null;
  due: string;
  sources: ChatSummarySourceRef[];
}

export interface ChatTaskSuggestionsResponse {
  suggestions: ChatTaskSuggestion[];
  messageCount: number;
  canAssignOthers: boolean;
  assignableMembers: AssignableMember[];
}

export interface ApplyChatTaskItemPayload {
  suggestionKey: string;
  title: string;
  description: string;
  assigneeId: string | null;
  due: string;
  sourceIds: string[];
}

export interface ApplyChatTaskItemResult {
  suggestionKey: string;
  title: string;
  status: "CREATED" | "DUPLICATE" | "FAILED";
  message: string;
  task: Task | null;
}

export interface ApplyChatTaskSuggestionsResponse {
  results: ApplyChatTaskItemResult[];
  createdCount: number;
  skippedDuplicateCount: number;
  failedCount: number;
}

export async function suggestRoomTasks(
  apiBase: string,
  roomId: string,
  token: string,
  limit: ChatSummaryLimit,
  messages: ChatSummaryMessageInput[],
  signal: AbortSignal,
): Promise<ChatTaskSuggestionsResponse> {
  const response = await fetch(
    `${apiBase}/api/v1/rooms/${encodeURIComponent(roomId)}/chat-task-suggestions`,
    {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${token}`,
      },
      body: JSON.stringify({
        limit,
        consent: true,
        messages,
      }),
      signal,
    },
  );

  if (!response.ok) {
    const err = (await response.json().catch(() => null)) as { message?: string } | null;
    if (response.status === 401 || response.status === 403) {
      throw new Error(err?.message || "Bạn không có quyền đề xuất/tạo task trong room này.");
    }
    throw new Error(err?.message || `Không thể đề xuất task từ chat (HTTP ${response.status}).`);
  }

  const data = (await response.json()) as Partial<ChatTaskSuggestionsResponse>;
  if (!data || !Array.isArray(data.suggestions)) {
    throw new Error("Kết quả AI trả về không đúng định dạng.");
  }

  return {
    suggestions: data.suggestions,
    messageCount: typeof data.messageCount === "number" ? data.messageCount : messages.length,
    canAssignOthers: !!data.canAssignOthers,
    assignableMembers: Array.isArray(data.assignableMembers) ? data.assignableMembers : [],
  };
}

export async function applyRoomTaskSuggestions(
  apiBase: string,
  roomId: string,
  token: string,
  payload: {
    requestId: string;
    autoAssign: boolean;
    items: ApplyChatTaskItemPayload[];
  },
  signal?: AbortSignal,
): Promise<ApplyChatTaskSuggestionsResponse> {
  const response = await fetch(
    `${apiBase}/api/v1/rooms/${encodeURIComponent(roomId)}/chat-task-suggestions/apply`,
    {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${token}`,
      },
      body: JSON.stringify(payload),
      signal,
    },
  );

  if (!response.ok) {
    const err = (await response.json().catch(() => null)) as { message?: string } | null;
    if (response.status === 401 || response.status === 403) {
      throw new Error(err?.message || "Bạn không có quyền tạo/giao task trong room này.");
    }
    throw new Error(err?.message || `Không thể tạo task từ đề xuất (HTTP ${response.status}).`);
  }

  const data = (await response.json()) as Partial<ApplyChatTaskSuggestionsResponse>;
  if (!data || !Array.isArray(data.results)) {
    throw new Error("Phản hồi tạo task không đúng định dạng.");
  }

  return {
    results: data.results,
    createdCount: typeof data.createdCount === "number" ? data.createdCount : 0,
    skippedDuplicateCount:
      typeof data.skippedDuplicateCount === "number" ? data.skippedDuplicateCount : 0,
    failedCount: typeof data.failedCount === "number" ? data.failedCount : 0,
  };
}

export function buildApplyPayloadFromDrafts(
  drafts: Array<{
    suggestionKey: string;
    title: string;
    description: string;
    assigneeId: string;
    due: string;
    sources: ChatSummarySourceRef[];
    removed?: boolean;
  }>,
): ApplyChatTaskItemPayload[] {
  return drafts
    .filter((d) => !d.removed)
    .map((d) => ({
      suggestionKey: d.suggestionKey,
      title: d.title.trim(),
      description: d.description.trim(),
      assigneeId: d.assigneeId ? d.assigneeId : null,
      due: d.due.trim(),
      sourceIds: d.sources.map((s) => s.id),
    }));
}
