import { useEffect, useRef, useState } from "react";
import {
  CHAT_SUMMARY_EMPTY_LABEL,
  CHAT_SUMMARY_LIMITS,
  CHAT_SUMMARY_TOTAL_CHAR_LIMIT,
  fetchRecentRoomMessagesForSummary,
  formatChatSummaryAsText,
  prepareSummaryPayload,
  summarizeRoomChat,
} from "../services/chatSummary";
import type {
  ChatSummaryItem,
  ChatSummaryLimit,
  ChatSummaryResult,
  PreparedSummaryMessages,
} from "../services/chatSummary";
import type { ChatMessage } from "../features/chat/ChatPanel";
import { Button, Field, Modal, Notice, Select, Spinner, useToast } from "./ui";

interface ChatSummaryDialogProps {
  apiBase: string;
  roomId?: string;
  token?: string | null;
  demo: boolean;
  loadedMessages: ChatMessage[];
  onClose: () => void;
}

function SummaryList({ items }: { items: ChatSummaryItem[] }) {
  if (!items.length) {
    return <p style={{ margin: "4px 0 0", opacity: 0.72 }}>{CHAT_SUMMARY_EMPTY_LABEL}</p>;
  }
  return (
    <ul style={{ margin: "4px 0 0", paddingLeft: 18, display: "grid", gap: 6 }}>
      {items.map((item, idx) => (
        <li key={idx}>
          <span>{item.text}</span>
          {item.sources?.length > 0 && (
            <div style={{ fontSize: 12, opacity: 0.72, marginTop: 2 }}>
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
        </li>
      ))}
    </ul>
  );
}

export function ChatSummaryDialog({
  apiBase,
  roomId,
  token,
  demo,
  loadedMessages,
  onClose,
}: ChatSummaryDialogProps) {
  const toast = useToast();
  const [limit, setLimit] = useState<ChatSummaryLimit>(50);
  const [prepared, setPrepared] = useState<PreparedSummaryMessages | null>(null);
  const [loadingHistory, setLoadingHistory] = useState(false);
  const [historyError, setHistoryError] = useState("");
  const [consent, setConsent] = useState(false);
  const [generating, setGenerating] = useState(false);
  const [aiError, setAiError] = useState("");
  const [result, setResult] = useState<ChatSummaryResult | null>(null);
  const [reloadNonce, setReloadNonce] = useState(0);

  const historyAbortRef = useRef<AbortController | null>(null);
  const aiAbortRef = useRef<AbortController | null>(null);

  useEffect(() => {
    return () => {
      historyAbortRef.current?.abort();
      aiAbortRef.current?.abort();
    };
  }, []);

  // Load recent chat history via REST (not WebSocket) and decrypt client-side when dialog opens or limit changes.
  useEffect(() => {
    historyAbortRef.current?.abort();
    setConsent(false);
    setResult(null);
    setAiError("");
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
    !historyError &&
    !rangeError &&
    msgCount > 0 &&
    consent &&
    !!roomId &&
    !!token;

  const handleSummarize = async () => {
    if (!canGenerate || !prepared || !roomId || !token || aiAbortRef.current) return;
    setGenerating(true);
    setAiError("");
    setResult(null);

    const controller = new AbortController();
    aiAbortRef.current = controller;
    const timeout = setTimeout(() => controller.abort("timeout"), 55_000);

    try {
      const summary = await summarizeRoomChat(
        apiBase,
        roomId,
        token,
        limit,
        prepared.messages,
        controller.signal,
      );
      if (!controller.signal.aborted) {
        setResult(summary);
      }
    } catch (err) {
      if (!controller.signal.aborted || controller.signal.reason === "timeout") {
        setAiError(
          controller.signal.reason === "timeout"
            ? "AI phản hồi quá lâu. Vui lòng thử lại."
            : err instanceof Error
              ? err.message
              : "Không thể tạo bản tóm tắt.",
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

  const handleCopy = async () => {
    if (!result) return;
    try {
      await navigator.clipboard.writeText(formatChatSummaryAsText(result));
      toast("Đã sao chép bản tóm tắt.");
    } catch {
      toast("Không thể sao chép vào clipboard.", true);
    }
  };

  return (
    <Modal title="Tóm tắt chat trong room" onClose={onClose} wide>
      <div className="form-stack document-ai-dialog">
        {demo && (
          <Notice>
            Chế độ demo không gửi dữ liệu tới Google Gemini. Vui lòng đăng nhập vào workspace thật để tạo bản tóm tắt.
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
            disabled={loadingHistory || generating}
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
              <Button onClick={() => setReloadNonce((n) => n + 1)}>
                Thử lại
              </Button>
            </div>
          </Notice>
        )}

        {!loadingHistory && !historyError && rangeError && <Notice tone="error">{rangeError}</Notice>}

        {!loadingHistory && !historyError && !rangeError && msgCount === 0 && (
          <Notice>Chưa có tin nhắn hợp lệ trong phạm vi này để tóm tắt.</Notice>
        )}

        {!loadingHistory && prepared && msgCount > 0 && (
          <details className="document-ai-source">
            <summary>Xem trước {msgCount} tin nhắn sẽ gửi cho AI</summary>
            <pre style={{ maxHeight: 220, overflowY: "auto", whiteSpace: "pre-wrap" }}>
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
            disabled={demo || loadingHistory || generating || msgCount === 0 || !!rangeError || !!historyError}
            onChange={(e) => {
              setConsent(e.target.checked);
              setResult(null);
            }}
          />
          <span>
            Tôi xác nhận gửi {msgCount} tin nhắn đã giải mã ở trên tới Google Gemini để tóm tắt. Không gửi khóa giải mã, không lưu bản tóm tắt vào room.
          </span>
        </label>

        {aiError && (
          <Notice tone="error">
            <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8 }}>
              <span>{aiError}</span>
              <Button disabled={!canGenerate} onClick={() => void handleSummarize()}>
                Thử lại
              </Button>
            </div>
          </Notice>
        )}

        {result && (
          <div
            style={{
              display: "grid",
              gap: 12,
              padding: 14,
              borderRadius: 10,
              border: "1px solid var(--border, rgba(0,0,0,0.12))",
              background: "var(--surface-subtle, rgba(0,0,0,0.02))",
            }}
          >
            <div>
              <strong>Tóm tắt chung</strong>
              <p style={{ margin: "4px 0 0", whiteSpace: "pre-wrap" }}>
                {result.overview || CHAT_SUMMARY_EMPTY_LABEL}
              </p>
            </div>
            <div>
              <strong>Quyết định đã thống nhất</strong>
              <SummaryList items={result.decisions} />
            </div>
            <div>
              <strong>Việc cần làm</strong>
              <SummaryList items={result.actionItems} />
            </div>
            <div>
              <strong>Vấn đề chưa giải quyết</strong>
              <SummaryList items={result.openIssues} />
            </div>
          </div>
        )}

        <div className="modal-actions document-ai-actions">
          <Button onClick={onClose}>Đóng</Button>
          {result && (
            <Button icon="copy" onClick={() => void handleCopy()}>
              Sao chép kết quả
            </Button>
          )}
          <Button
            variant={result ? "secondary" : "primary"}
            icon="sparkles"
            loading={generating}
            disabled={!canGenerate}
            onClick={() => void handleSummarize()}
          >
            {generating ? "Đang tạo tóm tắt…" : result ? "Tạo lại" : "Xác nhận & Tóm tắt"}
          </Button>
        </div>
      </div>
    </Modal>
  );
}
