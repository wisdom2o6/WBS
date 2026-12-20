import { useEffect, useRef, useState } from "react";
import {
  CHAT_SUMMARY_LIMITS,
  CHAT_SUMMARY_TOTAL_CHAR_LIMIT,
  fetchRecentRoomMessagesForSummary,
  prepareSummaryPayload,
} from "../services/chatSummary";
import type {
  ChatSummaryLimit,
  ChatSummarySourceRef,
  PreparedSummaryMessages,
} from "../services/chatSummary";
import {
  applyRoomTaskSuggestions,
  buildApplyPayloadFromDrafts,
  suggestRoomTasks,
} from "../services/chatTaskSuggestions";
import type {
  ApplyChatTaskSuggestionsResponse,
  AssignableMember,
} from "../services/chatTaskSuggestions";
import type { ChatMessage } from "../features/chat/ChatPanel";
import type { Task } from "../types/workspace";
import { Button, Field, Input, Modal, Notice, Select, Spinner, Textarea, useToast } from "./ui";

interface ChatTaskSuggestionsDialogProps {
  apiBase: string;
  roomId?: string;
  token?: string | null;
  demo: boolean;
  myUserId?: string;
  loadedMessages: ChatMessage[];
  onTasksCreated: (tasks: Task[]) => void;
  onClose: () => void;
}

interface EditableSuggestion {
  suggestionKey: string;
  title: string;
  description: string;
  assigneeNameHint: string;
  assigneeId: string;
  due: string;
  sources: ChatSummarySourceRef[];
}

export function ChatTaskSuggestionsDialog({
  apiBase,
  roomId,
  token,
  demo,
  myUserId,
  loadedMessages,
  onTasksCreated,
  onClose,
}: ChatTaskSuggestionsDialogProps) {
  const toast = useToast();
  const [limit, setLimit] = useState<ChatSummaryLimit>(50);
  const [prepared, setPrepared] = useState<PreparedSummaryMessages | null>(null);
  const [loadingHistory, setLoadingHistory] = useState(false);
  const [historyError, setHistoryError] = useState("");
  const [consent, setConsent] = useState(false);
  const [generating, setGenerating] = useState(false);
  const [aiError, setAiError] = useState("");
  const [drafts, setDrafts] = useState<EditableSuggestion[] | null>(null);
  const [members, setMembers] = useState<AssignableMember[]>([]);
  const [canAssignOthers, setCanAssignOthers] = useState(false);
  const [autoAssign, setAutoAssign] = useState(false);
  const [applying, setApplying] = useState(false);
  const [applyError, setApplyError] = useState("");
  const [applyResult, setApplyResult] = useState<ApplyChatTaskSuggestionsResponse | null>(null);
  const [reloadNonce, setReloadNonce] = useState(0);

  const historyAbortRef = useRef<AbortController | null>(null);
  const aiAbortRef = useRef<AbortController | null>(null);
  const applyInFlightRef = useRef(false);

  useEffect(() => {
    return () => {
      historyAbortRef.current?.abort();
      aiAbortRef.current?.abort();
    };
  }, []);

  useEffect(() => {
    historyAbortRef.current?.abort();
    setConsent(false);
    setDrafts(null);
    setAiError("");
    setApplyError("");
    setApplyResult(null);
    setAutoAssign(false);
    setHistoryError("");

    if (demo) {
      const sample = loadedMessages
        .filter((m) => !m.system && !m.status)
        .map((m, idx) => ({
          id: m.id || `sample-${idx + 1}`,
          sender: m.senderUsername,
          timestamp: m.timestamp,
          text: m.message,
          deleted: m.deleted,
        }));
      setPrepared(prepareSummaryPayload(sample, limit));
      setLoadingHistory(false);
      return;
    }

    if (!roomId || !token) {
      setPrepared(null);
      setHistoryError("Vui lòng đăng nhập và mở room hợp lệ để tải lịch sử chat.");
      return;
    }

    const controller = new AbortController();
    historyAbortRef.current = controller;
    setLoadingHistory(true);

    fetchRecentRoomMessagesForSummary(apiBase, roomId, token, limit, controller.signal)
      .then((data) => {
        if (!controller.signal.aborted) {
          setPrepared(data);
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setPrepared(null);
          setHistoryError(err instanceof Error ? err.message : "Không thể tải lịch sử chat.");
        }
      })
      .finally(() => {
        if (historyAbortRef.current === controller) {
          historyAbortRef.current = null;
          if (!controller.signal.aborted) setLoadingHistory(false);
        }
      });

    return () => controller.abort();
  }, [apiBase, roomId, token, demo, limit, reloadNonce, loadedMessages]);

  const msgCount = prepared?.messages.length ?? 0;
  const totalChars = prepared?.totalChars ?? 0;
  const rangeError = prepared?.error || null;
  const canGenerate =
    !demo &&
    !loadingHistory &&
    !generating &&
    !applying &&
    !historyError &&
    !rangeError &&
    msgCount > 0 &&
    consent &&
    !!roomId &&
    !!token;

  const handleSuggest = async () => {
    if (!canGenerate || !prepared || !roomId || !token || aiAbortRef.current) return;
    setGenerating(true);
    setAiError("");
    setDrafts(null);
    setApplyError("");
    setApplyResult(null);

    const controller = new AbortController();
    aiAbortRef.current = controller;
    const timeout = setTimeout(() => controller.abort("timeout"), 55_000);

    try {
      const res = await suggestRoomTasks(
        apiBase,
        roomId,
        token,
        limit,
        prepared.messages,
        controller.signal,
      );
      if (!controller.signal.aborted) {
        setMembers(res.assignableMembers);
        setCanAssignOthers(res.canAssignOthers);
        setDrafts(
          res.suggestions.map((s) => ({
            suggestionKey: s.suggestionKey,
            title: s.title,
            description: s.description || "",
            assigneeNameHint: s.assigneeNameHint || "",
            assigneeId: s.assigneeId || "",
            due: s.due || "",
            sources: s.sources || [],
          })),
        );
      }
    } catch (err) {
      if (!controller.signal.aborted || controller.signal.reason === "timeout") {
        setAiError(
          controller.signal.reason === "timeout"
            ? "AI phản hồi quá lâu. Vui lòng thử lại."
            : err instanceof Error
              ? err.message
              : "Không thể đề xuất task từ chat.",
        );
      }
    } finally {
      clearTimeout(timeout);
      if (aiAbortRef.current === controller) {
        aiAbortRef.current = null;
        if (!controller.signal.aborted || controller.signal.reason === "timeout") {
          setGenerating(false);
        }
      }
    }
  };

  const updateDraft = (idx: number, patch: Partial<EditableSuggestion>) => {
    setDrafts((prev) =>
      prev ? prev.map((item, i) => (i === idx ? { ...item, ...patch } : item)) : prev,
    );
  };

  const removeDraft = (idx: number) => {
    setDrafts((prev) => (prev ? prev.filter((_, i) => i !== idx) : prev));
  };

  const handleApply = async () => {
    if (!drafts || !drafts.length || !roomId || !token || applyInFlightRef.current) return;
    const items = buildApplyPayloadFromDrafts(drafts);
    if (items.some((item) => !item.title)) {
      setApplyError("Vui lòng nhập tên cho tất cả task trước khi tạo (hoặc xóa dòng trống).");
      return;
    }

    applyInFlightRef.current = true;
    setApplying(true);
    setApplyError("");
    setApplyResult(null);

    try {
      const requestId =
        typeof crypto !== "undefined" && typeof crypto.randomUUID === "function"
          ? crypto.randomUUID()
          : `${Date.now()}-${Math.random().toString(16).slice(2)}`;
      const res = await applyRoomTaskSuggestions(apiBase, roomId, token, {
        requestId,
        autoAssign,
        items,
      });
      setApplyResult(res);
      const createdTasks = res.results
        .filter((r) => r.status === "CREATED" && r.task)
        .map((r) => r.task as Task);
      if (createdTasks.length > 0) {
        onTasksCreated(createdTasks);
      }
      if (res.failedCount === 0) {
        toast(
          `Đã tạo ${res.createdCount} task${res.skippedDuplicateCount > 0 ? `, bỏ qua ${res.skippedDuplicateCount} task trùng` : ""}.`,
        );
      } else {
        toast(
          `Tạo thành công ${res.createdCount}, trùng ${res.skippedDuplicateCount}, thất bại ${res.failedCount}.`,
          true,
        );
      }
    } catch (err) {
      setApplyError(err instanceof Error ? err.message : "Không thể tạo task từ đề xuất.");
    } finally {
      applyInFlightRef.current = false;
      setApplying(false);
    }
  };

  const selectableMembers = canAssignOthers
    ? members
    : members.filter((m) => !myUserId || m.id === myUserId);

  return (
    <Modal title="AI đề xuất task từ chat" onClose={onClose} wide>
      <div className="form-stack document-ai-dialog">
        {demo && (
          <Notice>
            Chế độ demo không gửi dữ liệu tới Google Gemini hoặc tạo task thật. Vui lòng đăng nhập vào workspace thật để sử dụng tính năng này.
          </Notice>
        )}

        <Field
          label="Phạm vi tin nhắn gần nhất"
          hint={
            loadingHistory
              ? "Đang tải lịch sử chat qua REST…"
              : prepared
                ? `${msgCount} tin nhắn hợp lệ · ${totalChars.toLocaleString("vi-VN")} / ${CHAT_SUMMARY_TOTAL_CHAR_LIMIT.toLocaleString("vi-VN")} ký tự${
                    prepared.deletedCount > 0 ? ` (đã bỏ ${prepared.deletedCount} tin đã xóa)` : ""
                  }`
                : undefined
          }
        >
          <Select
            value={String(limit)}
            disabled={loadingHistory || generating || applying}
            onChange={(e) => setLimit(Number(e.target.value) as ChatSummaryLimit)}
          >
            {CHAT_SUMMARY_LIMITS.map((option) => (
              <option key={option} value={option}>
                {option} tin nhắn gần nhất
              </option>
            ))}
          </Select>
        </Field>

        {loadingHistory && (
          <div style={{ display: "flex", alignItems: "center", gap: 8, fontSize: 13 }}>
            <Spinner size={14} />
            <span>Đang tải và giải mã tin nhắn trong trình duyệt…</span>
          </div>
        )}

        {historyError && (
          <Notice tone="error">
            <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8 }}>
              <span>{historyError}</span>
              <Button onClick={() => setReloadNonce((n) => n + 1)}>Thử lại</Button>
            </div>
          </Notice>
        )}

        {!loadingHistory && !historyError && rangeError && <Notice tone="error">{rangeError}</Notice>}

        {!loadingHistory && !historyError && !rangeError && msgCount === 0 && (
          <Notice>Chưa có tin nhắn hợp lệ trong phạm vi này để đề xuất task.</Notice>
        )}

        {!loadingHistory && prepared && msgCount > 0 && (
          <details className="document-ai-source">
            <summary>Xem trước {msgCount} tin nhắn sẽ gửi cho AI</summary>
            <pre style={{ maxHeight: 180, overflowY: "auto", whiteSpace: "pre-wrap" }}>
              {prepared.messages
                .map(
                  (m) =>
                    `[${m.sender}${m.timestamp ? ` · ${m.timestamp}` : ""}] ${m.text}`,
                )
                .join("\n")}
            </pre>
          </details>
        )}

        <label className="document-ai-consent">
          <input
            type="checkbox"
            checked={consent}
            disabled={demo || loadingHistory || generating || applying || msgCount === 0 || !!rangeError || !!historyError}
            onChange={(e) => {
              setConsent(e.target.checked);
              setDrafts(null);
              setApplyResult(null);
            }}
          />
          <span>
            Tôi xác nhận gửi {msgCount} tin nhắn đã giải mã ở trên tới Google Gemini để đề xuất task. Không gửi khóa giải mã, không lưu plaintext chat vào log.
          </span>
        </label>

        {aiError && (
          <Notice tone="error">
            <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8 }}>
              <span>{aiError}</span>
              <Button disabled={!canGenerate} onClick={() => void handleSuggest()}>
                Thử lại
              </Button>
            </div>
          </Notice>
        )}

        {drafts && drafts.length === 0 && (
          <Notice>Không tìm thấy việc cần làm rõ ràng nào trong đoạn chat đã chọn.</Notice>
        )}

        {drafts && drafts.length > 0 && !applyResult && (
          <div style={{ display: "grid", gap: 10 }}>
            <div style={{ fontSize: 13, opacity: 0.8 }}>
              Tìm thấy <strong>{drafts.length}</strong> task đề xuất. Bạn có thể chỉnh sửa, bỏ từng task và chọn người được giao trước khi xác nhận.
            </div>
            {!canAssignOthers && (
              <Notice>
                Bạn không phải Owner workspace nên chỉ có thể để chưa phân công hoặc tự nhận task cho bản thân.
              </Notice>
            )}
            <div style={{ display: "grid", gap: 10, maxHeight: 360, overflowY: "auto", paddingRight: 2 }}>
              {drafts.map((item, idx) => (
                <div
                  key={`${item.suggestionKey}-${idx}`}
                  style={{
                    display: "grid",
                    gap: 8,
                    padding: 12,
                    borderRadius: 10,
                    border: "1px solid var(--border, rgba(0,0,0,0.12))",
                    background: "var(--surface-subtle, rgba(0,0,0,0.02))",
                  }}
                >
                  <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8 }}>
                    <strong style={{ fontSize: 13 }}>Đề xuất #{idx + 1}</strong>
                    <Button
                      variant="ghost"
                      disabled={applying}
                      onClick={() => removeDraft(idx)}
                    >
                      Bỏ
                    </Button>
                  </div>

                  <Field label="Tên task">
                    <Input
                      value={item.title}
                      disabled={applying}
                      placeholder="Nhập tên task…"
                      onChange={(e) => updateDraft(idx, { title: e.target.value })}
                    />
                  </Field>

                  <Field label="Mô tả ngắn">
                    <Textarea
                      rows={2}
                      value={item.description}
                      disabled={applying}
                      placeholder="Mô tả ngắn (không bắt buộc)…"
                      onChange={(e) => updateDraft(idx, { description: e.target.value })}
                    />
                  </Field>

                  <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: 8 }}>
                    <Field
                      label="Người được giao"
                      hint={
                        item.assigneeNameHint && !item.assigneeId
                          ? `Chat nhắc tới: "${item.assigneeNameHint}" (chưa khớp duy nhất thành viên)`
                          : undefined
                      }
                    >
                      <Select
                        value={item.assigneeId}
                        disabled={applying}
                        onChange={(e) => updateDraft(idx, { assigneeId: e.target.value })}
                      >
                        <option value="">Chưa phân công</option>
                        {selectableMembers.map((m) => (
                          <option key={m.id} value={m.id}>
                            {m.fullName} (@{m.username})
                          </option>
                        ))}
                      </Select>
                    </Field>

                    <Field label="Hạn chót">
                      <Input
                        value={item.due}
                        disabled={applying}
                        placeholder="Để trống nếu không nêu rõ"
                        onChange={(e) => updateDraft(idx, { due: e.target.value })}
                      />
                    </Field>
                  </div>

                  {item.sources.length > 0 && (
                    <div style={{ fontSize: 12, opacity: 0.72 }}>
                      Nguồn:{" "}
                      {item.sources.map((src, sIdx) => (
                        <span key={`${src.id}-${sIdx}`} title={`ID: ${src.id}`}>
                          {sIdx > 0 ? " · " : ""}
                          {src.sender}
                          {src.timestamp ? ` (${src.timestamp})` : ""} [{src.id.slice(0, 8)}]
                        </span>
                      ))}
                    </div>
                  )}
                </div>
              ))}
            </div>

            <label className="document-ai-consent">
              <input
                type="checkbox"
                checked={autoAssign}
                disabled={applying}
                onChange={(e) => setAutoAssign(e.target.checked)}
              />
              <span>
                <strong>Tự động tạo và giao</strong> theo cơ chế giao task bình thường của WBS (nếu không xác định được người nhận hợp lệ thì để chưa phân công).
              </span>
            </label>
          </div>
        )}

        {applyError && <Notice tone="error">{applyError}</Notice>}

        {applyResult && (
          <div
            style={{
              display: "grid",
              gap: 8,
              padding: 12,
              borderRadius: 10,
              border: "1px solid var(--border, rgba(0,0,0,0.12))",
              background: "var(--surface-subtle, rgba(0,0,0,0.02))",
            }}
          >
            <strong>
              Kết quả: {applyResult.createdCount} thành công · {applyResult.skippedDuplicateCount} trùng (đã bỏ qua) · {applyResult.failedCount} thất bại
            </strong>
            <ul style={{ margin: 0, paddingLeft: 18, display: "grid", gap: 6 }}>
              {applyResult.results.map((r, idx) => (
                <li key={`${r.suggestionKey}-${idx}`}>
                  <strong>{r.title || "(không tên)"}</strong> —{" "}
                  <span>
                    {r.status === "CREATED"
                      ? "✅ Thành công"
                      : r.status === "DUPLICATE"
                        ? "⏭️ Bỏ qua (trùng)"
                        : "❌ Thất bại"}
                  </span>
                  {r.message ? `: ${r.message}` : ""}
                </li>
              ))}
            </ul>
          </div>
        )}

        <div className="modal-actions document-ai-actions">
          <Button onClick={onClose}>Đóng</Button>
          <Button
            variant={drafts ? "secondary" : "primary"}
            icon="sparkles"
            loading={generating}
            disabled={!canGenerate}
            onClick={() => void handleSuggest()}
          >
            {generating ? "Đang phân tích…" : drafts ? "Phân tích lại" : "Đề xuất task"}
          </Button>
          {drafts && drafts.length > 0 && !applyResult && (
            <Button
              variant="primary"
              loading={applying}
              disabled={applying || generating}
              onClick={() => void handleApply()}
            >
              {applying
                ? "Đang tạo task…"
                : autoAssign
                  ? "Tự động tạo và giao"
                  : "Tạo và giao"}
            </Button>
          )}
        </div>
      </div>
    </Modal>
  );
}
