import { decryptMessage } from "../utils/cryptoUtils.ts";

export const CHAT_SUMMARY_LIMITS = [20, 50, 100] as const;
export type ChatSummaryLimit = (typeof CHAT_SUMMARY_LIMITS)[number];

export const CHAT_SUMMARY_MESSAGE_CHAR_LIMIT = 2000;
export const CHAT_SUMMARY_TOTAL_CHAR_LIMIT = 24000;
export const CHAT_SUMMARY_EMPTY_LABEL = "Chưa thấy trong đoạn chat";

export interface ChatSummaryMessageInput {
  id: string;
  sender: string;
  timestamp: string;
  text: string;
  deleted?: boolean;
}

export interface ChatSummarySourceRef {
  id: string;
  sender: string;
  timestamp: string;
}

export interface ChatSummaryItem {
  text: string;
  sources: ChatSummarySourceRef[];
}

export interface ChatSummaryResult {
  overview: string;
  decisions: ChatSummaryItem[];
  actionItems: ChatSummaryItem[];
  openIssues: ChatSummaryItem[];
  messageCount: number;
}

export interface RawRoomMessage {
  id?: string | number;
  senderName?: string;
  senderUsername?: string;
  content?: string;
  message?: string;
  timestamp?: string;
  deleted?: boolean;
}

const isUuid = (value?: string) =>
  !!value && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value);

export function formatSummaryTimestamp(raw?: string): string {
  if (!raw) return "";
  const d = new Date(raw);
  if (Number.isNaN(d.getTime())) return raw;
  return d.toLocaleString("vi-VN", {
    day: "2-digit",
    month: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
  });
}

export interface PreparedSummaryMessages {
  messages: ChatSummaryMessageInput[];
  totalChars: number;
  deletedCount: number;
  error: string | null;
}

export function prepareSummaryPayload(
  items: ChatSummaryMessageInput[],
  limit: ChatSummaryLimit,
): PreparedSummaryMessages {
  let deletedCount = 0;
  const active: ChatSummaryMessageInput[] = [];

  for (const item of items) {
    const trimmed = (item.text ?? "").trim();
    if (item.deleted || trimmed === "[Tin nhắn đã bị xóa]") {
      deletedCount++;
      continue;
    }
    if (!trimmed) continue;
    active.push({
      id: item.id || "",
      sender: item.sender?.trim() || "Thành viên",
      timestamp: item.timestamp?.trim() || "",
      text: trimmed,
      deleted: false,
    });
  }

  const sliced = active.slice(-limit);
  let totalChars = 0;
  let error: string | null = null;

  for (const msg of sliced) {
    if (msg.text.length > CHAT_SUMMARY_MESSAGE_CHAR_LIMIT) {
      error = `Có tin nhắn vượt quá ${CHAT_SUMMARY_MESSAGE_CHAR_LIMIT.toLocaleString("vi-VN")} ký tự. Vui lòng chọn phạm vi nhỏ hơn.`;
      break;
    }
    totalChars += msg.text.length;
  }

  if (!error && totalChars > CHAT_SUMMARY_TOTAL_CHAR_LIMIT) {
    error = `Tổng nội dung vượt quá ${CHAT_SUMMARY_TOTAL_CHAR_LIMIT.toLocaleString("vi-VN")} ký tự (${totalChars.toLocaleString("vi-VN")}). Vui lòng chọn ít tin nhắn hơn.`;
  }

  return { messages: sliced, totalChars, deletedCount, error };
}

export async function fetchRecentRoomMessagesForSummary(
  apiBase: string,
  roomId: string,
  token: string,
  limit: ChatSummaryLimit,
  signal: AbortSignal,
): Promise<PreparedSummaryMessages> {
  const response = await fetch(
    `${apiBase}/api/v1/rooms/${encodeURIComponent(roomId)}/messages?limit=${limit}`,
    {
      method: "GET",
      headers: { Authorization: `Bearer ${token}` },
      signal,
    },
  );

  if (!response.ok) {
    const err = (await response.json().catch(() => null)) as { message?: string } | null;
    if (response.status === 401 || response.status === 403) {
      throw new Error(err?.message || "Bạn không còn quyền xem tin nhắn trong room này.");
    }
    throw new Error(err?.message || `Không thể tải lịch sử chat (HTTP ${response.status}).`);
  }

  const data = await response.json();
  const rawList: RawRoomMessage[] = Array.isArray(data)
    ? data
    : Array.isArray(data?.messages)
      ? data.messages
      : [];

  const decrypted: ChatSummaryMessageInput[] = await Promise.all(
    rawList.map(async (item) => {
      const cipher = item.message ?? item.content ?? "";
      let plain = cipher;
      if (!item.deleted && cipher) {
        try {
          plain = await decryptMessage(cipher, roomId);
        } catch {
          // Giữ nguyên nếu là tin nhắn cũ chưa mã hóa.
        }
      }
      const sender =
        [item.senderName, item.senderUsername].find((n) => n && !isUuid(n)) || "Thành viên";
      return {
        id: item.id !== undefined ? String(item.id) : "",
        sender,
        timestamp: formatSummaryTimestamp(item.timestamp),
        text: item.deleted ? "[Tin nhắn đã bị xóa]" : plain,
        deleted: !!item.deleted,
      };
    }),
  );

  return prepareSummaryPayload(decrypted, limit);
}

export async function summarizeRoomChat(
  apiBase: string,
  roomId: string,
  token: string,
  limit: ChatSummaryLimit,
  messages: ChatSummaryMessageInput[],
  signal: AbortSignal,
): Promise<ChatSummaryResult> {
  const response = await fetch(
    `${apiBase}/api/v1/rooms/${encodeURIComponent(roomId)}/chat-summary`,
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
      throw new Error(err?.message || "Bạn không có quyền tóm tắt chat trong room này.");
    }
    throw new Error(err?.message || `Không thể tóm tắt chat (HTTP ${response.status}).`);
  }

  const data = (await response.json()) as Partial<ChatSummaryResult>;
  if (
    !data ||
    typeof data.overview !== "string" ||
    !Array.isArray(data.decisions) ||
    !Array.isArray(data.actionItems) ||
    !Array.isArray(data.openIssues)
  ) {
    throw new Error("Kết quả AI trả về không đúng định dạng.");
  }

  return {
    overview: data.overview.trim() || CHAT_SUMMARY_EMPTY_LABEL,
    decisions: data.decisions,
    actionItems: data.actionItems,
    openIssues: data.openIssues,
    messageCount: typeof data.messageCount === "number" ? data.messageCount : messages.length,
  };
}

function formatSectionItems(items: ChatSummaryItem[]): string {
  if (!items.length) return `- ${CHAT_SUMMARY_EMPTY_LABEL}`;
  return items
    .map((item) => {
      const refs = item.sources?.length
        ? ` (Nguồn: ${item.sources
            .map((s) => `${s.sender}${s.timestamp ? ` ${s.timestamp}` : ""} [${s.id.slice(0, 8)}]`)
            .join(", ")})`
        : "";
      return `- ${item.text}${refs}`;
    })
    .join("\n");
}

export function formatChatSummaryAsText(result: ChatSummaryResult): string {
  return [
    "Tóm tắt chung:",
    result.overview || CHAT_SUMMARY_EMPTY_LABEL,
    "",
    "Quyết định đã thống nhất:",
    formatSectionItems(result.decisions),
    "",
    "Việc cần làm:",
    formatSectionItems(result.actionItems),
    "",
    "Vấn đề chưa giải quyết:",
    formatSectionItems(result.openIssues),
  ].join("\n");
}
