import { useEffect, useRef, useState } from "react";
import { useParams, useSearchParams } from "react-router-dom";
import axios from "axios";
import { useWorkspace } from "../../context/WorkspaceContext";
import { useAuth } from "../../context/AuthContext";
import {
  Avatar,
  Button,
  Confirm,
  DownloadLink,
  EmptyState,
  IconButton,
  Input,
  Spinner,
  Textarea,
  useToast,
} from "../../components/ui";
import { Icon } from "../../components/Icon";
import { ProtectedImage } from "../../components/ProtectedImage";
import { ChatSummaryDialog } from "../../components/ChatSummaryDialog";
import { ChatTaskSuggestionsDialog } from "../../components/ChatTaskSuggestionsDialog";
import { StatusIndicator } from "../../components/patterns";
import { errorMessage } from "../../services/workspace";
import { isProtectedUpload, openProtectedFile } from "../../utils/protectedFiles";

export interface ChatMessage {
  id?: string;
  clientMessageId?: string;
  senderId?: string;
  senderUsername: string;
  message: string;
  timestamp: string;
  replyToId?: string;
  replyTo?: string;
  pinned?: boolean;
  edited?: boolean;
  deleted?: boolean;
  reactions?: { icon: string; users: string[] }[];
  attachment?: { id?: string; name: string; url: string; type: string };
  attachmentUrl?: string;
  /** Local delivery state; absent once the server echo arrives. */
  status?: "sending" | "failed";
  /** System notices such as "Sarah created this room". */
  system?: boolean;
  /** Render the "New messages" divider before this message. */
  unreadBoundary?: boolean;
}

const REACTIONS = [
  { icon: "heart", label: "Love" },
  { icon: "check", label: "Agree" },
  { icon: "thumbs-up", label: "Thumbs Up" },
  { icon: "star", label: "Important" },
];

export const API_ENDPOINT =
  (import.meta.env.VITE_API_URL as string | undefined)?.replace(/\/$/, "") ||
  (import.meta.env.VITE_API_URL || "http://localhost:8080").replace(/\/$/, "");

const now = () =>
  new Date().toLocaleTimeString("en", { hour: "2-digit", minute: "2-digit" });

function msgKey(m: ChatMessage, fallbackIndex?: number): string {
  return m.id || m.clientMessageId || (fallbackIndex !== undefined ? `idx-${fallbackIndex}` : "");
}

function parseReply(m: ChatMessage) {
  if (m.replyTo || !m.message.startsWith("↳ ") || !m.message.includes("\n"))
    return { reply: m.replyTo, body: m.message };
  const [first, ...rest] = m.message.split("\n");
  return { reply: first.slice(2), body: rest.join("\n") };
}

export interface ChatPanelProps {
  messages: ChatMessage[];
  setMessages: React.Dispatch<React.SetStateAction<ChatMessage[]>>;
  connected: boolean;
  connection: "connecting" | "connected" | "reconnecting" | "failed";
  onSend: (
    message: string,
    options?: {
      clientMessageId?: string;
      replyToId?: string;
      attachmentFileId?: string;
      mentionedUserIds?: string[];
      mentionAll?: boolean;
    },
  ) => boolean | Promise<boolean>;
  onEdit?: (messageId: string, newPlainText: string) => boolean | void | Promise<boolean | void>;
  onDelete?: (messageId: string) => boolean | void | Promise<boolean | void>;
  onPin?: (messageId: string, pinned: boolean) => void | Promise<void>;
  onReact?: (messageId: string, icon: string) => void | Promise<void>;
  onLoadMore?: () => void | Promise<void>;
  hasMore?: boolean;
  loadingMore?: boolean;
  typingUsers?: string[];
  onTyping?: (isTyping: boolean) => void;
  readOnly?: boolean;
  role?: string;
  onUnreadCountChange?: (count: number) => void;
}

export function ChatPanel({
  messages,
  setMessages,
  connected,
  connection,
  onSend,
  onEdit,
  onDelete,
  onPin,
  onReact,
  onLoadMore,
  hasMore = false,
  loadingMore = false,
  typingUsers = [],
  onTyping,
  readOnly,
  role,
  onUnreadCountChange,
}: ChatPanelProps) {
  const { roomId } = useParams<{ roomId: string }>();
  const { demo, members, can, setTasks } = useWorkspace();
  const { user, token } = useAuth();
  const username = demo ? "alex" : user?.username;
  const displayName = demo ? "Alex" : user?.fullName || user?.username;
  const myUserId = demo ? undefined : user?.id || user?.userId;
  const canPost = readOnly !== undefined ? !readOnly : can.edit;
  const isOwner = role?.toUpperCase() === "OWNER";

  const [query, setQuery] = useState("");
  const [text, setText] = useState("");
  const [reply, setReply] = useState<ChatMessage | null>(null);
  const [editingKey, setEditingKey] = useState<string | null>(null);
  const [selectedKey, setSelectedKey] = useState<string | null>(null);
  const [reactingKey, setReactingKey] = useState<string | null>(null);
  const [deletingTarget, setDeletingTarget] = useState<ChatMessage | null>(null);
  const [showPins, setShowPins] = useState(false);
  const [showSummary, setShowSummary] = useState(false);
  const [showTaskSuggestions, setShowTaskSuggestions] = useState(false);
  const [mention, setMention] = useState(false);
  const [attachment, setAttachment] = useState<ChatMessage["attachment"]>();
  const [uploadingFile, setUploadingFile] = useState(false);
  const [unreadCount, setUnreadCount] = useState(0);
  const [firstUnreadKey, setFirstUnreadKey] = useState<string | null>(null);
  const [unreadDirection, setUnreadDirection] = useState<"up" | "down">("up");
  const [highlightedKey, setHighlightedKey] = useState<string | null>(null);
  const [searchParams, setSearchParams] = useSearchParams();
  const targetMessageId = searchParams.get("messageId");

  useEffect(() => {
    onUnreadCountChange?.(unreadCount);
  }, [onUnreadCountChange, unreadCount]);

  useEffect(() => {
    if (!targetMessageId || messages.length === 0) return;
    const idx = messages.findIndex(
      (m) => m.id === targetMessageId || m.clientMessageId === targetMessageId,
    );
    if (idx < 0) return;
    const key = msgKey(messages[idx], idx);
    setShowPins(false);
    requestAnimationFrame(() => {
      const el = timelineRef.current?.querySelector(
        `[data-msg-key="${CSS.escape(key)}"]`,
      );
      if (el) {
        el.scrollIntoView({ block: "center", behavior: "smooth" });
        setHighlightedKey(key);
        setTimeout(() => {
          setHighlightedKey((prev) => (prev === key ? null : prev));
        }, 3000);
        const next = new URLSearchParams(searchParams);
        next.delete("messageId");
        setSearchParams(next, { replace: true });
      }
    });
  }, [messages, searchParams, setSearchParams, targetMessageId]);

  const file = useRef<HTMLInputElement>(null);
  const timelineRef = useRef<HTMLDivElement>(null);
  const bottom = useRef<HTMLDivElement>(null);
  const isAtBottomRef = useRef(true);
  const prevMsgCountRef = useRef(messages.length);
  const hasInitialScrollRef = useRef(false);
  const savedScrollTopRef = useRef<number | null>(null);
  const wasAtBottomBeforePinsRef = useRef(true);
  const suppressAutoClearRef = useRef(false);
  const typingTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const isTypingRef = useRef(false);
  const sendingRef = useRef(false);
  const toast = useToast();

  const live = demo || connected;
  const userStorageKey = myUserId || username || displayName || "anon";
  const lastReadStorageKey = roomId
    ? `wbs:chat:last-read:${roomId}:${userStorageKey}`
    : null;

  const readLastReadKey = () => {
    if (!lastReadStorageKey) return null;
    try {
      return window.localStorage.getItem(lastReadStorageKey);
    } catch {
      return null;
    }
  };

  const persistLastReadKey = (key?: string | null) => {
    if (!lastReadStorageKey || !key) return;
    try {
      window.localStorage.setItem(lastReadStorageKey, key);
    } catch {
      // Ignore storage quota/privacy mode errors
    }
  };

  const getLatestMessageKey = (list: ChatMessage[]) => {
    for (let i = list.length - 1; i >= 0; i -= 1) {
      const k = msgKey(list[i], i);
      if (k) return k;
    }
    return null;
  };

  const updateUnreadDirection = (targetKey: string | null) => {
    const container = timelineRef.current;
    if (!container || !targetKey) return;
    const target = container.querySelector(
      `[data-msg-key="${CSS.escape(targetKey)}"]`,
    );
    if (!target) return;
    const cRect = container.getBoundingClientRect();
    const tRect = target.getBoundingClientRect();
    setUnreadDirection(tRect.top < cRect.top + 40 ? "up" : "down");
  };

  const isOwnMessage = (m: ChatMessage) =>
    (!!myUserId && m.senderId === myUserId) ||
    m.senderUsername === username ||
    m.senderUsername === displayName;

  const markAllRead = () => {
    const latest = getLatestMessageKey(messages);
    if (latest) persistLastReadKey(latest);
    setUnreadCount(0);
    setFirstUnreadKey(null);
  };

  const scrollToBottom = (behavior: ScrollBehavior = "smooth") => {
    bottom.current?.scrollIntoView({ block: "nearest", behavior });
    isAtBottomRef.current = true;
    markAllRead();
  };

  const openConversationTab = () => {
    if (!showPins) return;
    setShowPins(false);
    requestAnimationFrame(() => {
      const el = timelineRef.current;
      if (!el) return;
      if (wasAtBottomBeforePinsRef.current || savedScrollTopRef.current === null) {
        suppressAutoClearRef.current = unreadCount > 0;
        bottom.current?.scrollIntoView({ block: "nearest", behavior: "auto" });
        isAtBottomRef.current = true;
        requestAnimationFrame(() => {
          suppressAutoClearRef.current = false;
          if (firstUnreadKey) updateUnreadDirection(firstUnreadKey);
        });
      } else {
        el.scrollTop = savedScrollTopRef.current;
        if (firstUnreadKey) updateUnreadDirection(firstUnreadKey);
      }
    });
  };

  const openPinsTab = () => {
    if (showPins) return;
    const el = timelineRef.current;
    if (el) {
      savedScrollTopRef.current = el.scrollTop;
      wasAtBottomBeforePinsRef.current =
        el.scrollHeight - el.scrollTop - el.clientHeight < 80;
    }
    setShowPins(true);
  };

  const scrollToUnread = () => {
    const jump = () => {
      if (firstUnreadKey) {
        const target = timelineRef.current?.querySelector(
          `[data-msg-key="${CSS.escape(firstUnreadKey)}"]`,
        );
        if (target) {
          target.scrollIntoView({ block: "center", behavior: "smooth" });
          markAllRead();
          return;
        }
      }
      scrollToBottom("smooth");
    };
    if (showPins) {
      setShowPins(false);
      requestAnimationFrame(() => requestAnimationFrame(jump));
      return;
    }
    jump();
  };

  const handleTimelineScroll = () => {
    if (showPins) return;
    const el = timelineRef.current;
    if (!el) return;
    const distanceFromBottom = el.scrollHeight - el.scrollTop - el.clientHeight;
    const atBottom = distanceFromBottom < 80;
    isAtBottomRef.current = atBottom;
    if (firstUnreadKey) {
      updateUnreadDirection(firstUnreadKey);
    }
    if (atBottom && unreadCount > 0 && !suppressAutoClearRef.current) {
      markAllRead();
    }
  };

  useEffect(() => {
    if (!hasInitialScrollRef.current && messages.length > 0) {
      hasInitialScrollRef.current = true;
      prevMsgCountRef.current = messages.length;

      const savedKey = readLastReadKey();
      let unreadList: { msg: ChatMessage; idx: number }[] = [];

      if (savedKey) {
        const savedIdx = messages.findIndex(
          (m, i) => msgKey(m, i) === savedKey,
        );
        if (savedIdx >= 0) {
          unreadList = messages
            .map((msg, idx) => ({ msg, idx }))
            .filter(
              ({ msg, idx }) =>
                idx > savedIdx && !msg.system && !isOwnMessage(msg),
            );
        }
      } else {
        const boundaryIdx = messages.findIndex((m) => m.unreadBoundary);
        if (boundaryIdx >= 0) {
          unreadList = messages
            .map((msg, idx) => ({ msg, idx }))
            .filter(
              ({ msg, idx }) =>
                idx >= boundaryIdx && !msg.system && !isOwnMessage(msg),
            );
        }
      }

      if (unreadList.length > 0) {
        const targetKey = msgKey(unreadList[0].msg, unreadList[0].idx);
        setUnreadCount(unreadList.length);
        setFirstUnreadKey(targetKey);
        setUnreadDirection("up");
        suppressAutoClearRef.current = true;
        bottom.current?.scrollIntoView({ block: "nearest", behavior: "auto" });
        isAtBottomRef.current = true;
        requestAnimationFrame(() => {
          updateUnreadDirection(targetKey);
          setTimeout(() => {
            suppressAutoClearRef.current = false;
          }, 200);
        });
      } else {
        bottom.current?.scrollIntoView({ block: "nearest", behavior: "auto" });
        isAtBottomRef.current = true;
        const latest = getLatestMessageKey(messages);
        if (latest) persistLastReadKey(latest);
      }
      return;
    }

    const prevCount = prevMsgCountRef.current;
    prevMsgCountRef.current = messages.length;
    if (messages.length <= prevCount) return;

    const added = messages.slice(prevCount);
    const hasOwn = added.some((m) => !m.system && isOwnMessage(m));
    const incomingFromOthers = added.filter(
      (m) => !m.system && !isOwnMessage(m),
    );

    if (hasOwn || (isAtBottomRef.current && !showPins && unreadCount === 0)) {
      bottom.current?.scrollIntoView({ block: "nearest", behavior: "smooth" });
      isAtBottomRef.current = true;
      markAllRead();
    } else if (incomingFromOthers.length > 0) {
      const nextFirstKey =
        firstUnreadKey || msgKey(incomingFromOthers[0], prevCount);
      setUnreadCount((c) => c + incomingFromOthers.length);
      setFirstUnreadKey(nextFirstKey);
      requestAnimationFrame(() => updateUnreadDirection(nextFirstKey));
    }
  }, [messages.length, showPins]);

  useEffect(() => {
    return () => {
      if (typingTimerRef.current) clearTimeout(typingTimerRef.current);
    };
  }, []);

  const notifyTyping = (active: boolean) => {
    if (demo || !onTyping) return;
    if (active) {
      if (!isTypingRef.current) {
        isTypingRef.current = true;
        onTyping(true);
      }
      if (typingTimerRef.current) clearTimeout(typingTimerRef.current);
      typingTimerRef.current = setTimeout(() => {
        isTypingRef.current = false;
        onTyping(false);
      }, 2500);
    } else {
      if (typingTimerRef.current) clearTimeout(typingTimerRef.current);
      if (isTypingRef.current) {
        isTypingRef.current = false;
        onTyping(false);
      }
    }
  };

  const nameFor = (u: string) =>
    members.find((p) => p.username === u || p.fullName === u)?.fullName ||
    u ||
    "Member";

  const avatarFor = (u: string, senderId?: string) => {
    const matched = members.find(
      (p) =>
        (!!senderId && p.userId === senderId) ||
        p.username === u ||
        p.fullName === u,
    );
    if (matched?.avatarUrl) return matched.avatarUrl;
    if (
      user?.avatarUrl &&
      ((!!myUserId && senderId === myUserId) ||
        u === username ||
        u === displayName)
    ) {
      return user.avatarUrl;
    }
    return undefined;
  };

  const patchByKey = (targetKey: string, patch: Partial<ChatMessage>) =>
    setMessages((prev) =>
      prev.map((m, i) => (msgKey(m, i) === targetKey ? { ...m, ...patch } : m)),
    );

  const deliver = async (
    clientMessageId: string,
    body: string,
    options?: {
      replyToId?: string;
      attachmentFileId?: string;
      mentionedUserIds?: string[];
      mentionAll?: boolean;
    },
  ) => {
    if (demo) {
      setTimeout(() => {
        setMessages((prev) =>
          prev.map((m) =>
            m.clientMessageId === clientMessageId
              ? { ...m, id: m.id || clientMessageId, status: undefined }
              : m,
          ),
        );
      }, 450);
      return;
    }
    try {
      const ok = await onSend(body, {
        clientMessageId,
        replyToId: options?.replyToId,
        attachmentFileId: options?.attachmentFileId,
        mentionedUserIds: options?.mentionedUserIds,
        mentionAll: options?.mentionAll,
      });
      if (!ok) {
        setMessages((prev) =>
          prev.map((m) =>
            m.clientMessageId === clientMessageId
              ? { ...m, status: "failed" }
              : m,
          ),
        );
      }
    } catch {
      setMessages((prev) =>
        prev.map((m) =>
          m.clientMessageId === clientMessageId
            ? { ...m, status: "failed" }
            : m,
        ),
      );
    }
  };

  const send = () => {
    if ((!text.trim() && !attachment) || !canPost || uploadingFile) return;

    // 1. Chế độ chỉnh sửa tin nhắn
    if (editingKey !== null) {
      const target = messages.find((m, i) => msgKey(m, i) === editingKey);
      const trimmed = text.trim();
      if (!trimmed || !target) return;

      const previousMessage = target.message;
      const previousEdited = target.edited;
      patchByKey(editingKey, { message: trimmed, edited: true });

      if (!demo && target.id && onEdit) {
        void Promise.resolve(onEdit(target.id, trimmed)).then((ok) => {
          if (ok === false) {
            patchByKey(editingKey, {
              message: previousMessage,
              edited: previousEdited,
            });
          }
        });
      }
      setEditingKey(null);
      setText("");
      notifyTyping(false);
      return;
    }

    if (sendingRef.current) return;

    if (!demo && !connected) {
      toast("Chat is disconnected. Your draft has not been sent.", true);
      return;
    }

    sendingRef.current = true;
    const body = text.trim() || (attachment ? `Shared ${attachment.name}` : "");
    const mentionAll = /(?:^|\s)@all\b/i.test(body);
    const mentionedUserIds = members
      .filter((m) => {
        if (!m.username) return false;
        const escaped = m.username.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
        return new RegExp(`(?:^|\\s)@${escaped}\\b`, "i").test(body);
      })
      .map((m) => m.userId);
    const clientMessageId = crypto.randomUUID();
    const replyPreview = reply
      ? `${nameFor(reply.senderUsername)}: ${parseReply(reply).body}`
      : undefined;
    const replyToId = reply?.id;
    const attachmentFileId = attachment?.id;

    // Không gán id giả = clientMessageId để tránh gọi API sửa/xóa với UUID chưa tồn tại trong DB
    setMessages((prev) => [
      ...prev,
      {
        id: demo ? clientMessageId : undefined,
        clientMessageId,
        senderId: myUserId,
        senderUsername: displayName || username || "you",
        message: body,
        timestamp: now(),
        replyToId,
        replyTo: replyPreview,
        attachment,
        status: "sending",
      },
    ]);

    void deliver(clientMessageId, body, {
      replyToId,
      attachmentFileId,
      mentionedUserIds: mentionedUserIds.length ? mentionedUserIds : undefined,
      mentionAll: mentionAll || undefined,
    }).finally(() => {
      sendingRef.current = false;
    });
    setText("");
    setReply(null);
    setAttachment(undefined);
    notifyTyping(false);
  };

  const toggleReaction = (target: ChatMessage, key: string, icon: string) => {
    if (!target || target.deleted || target.status) return;

    const me = displayName || username || "alex";
    setMessages((prev) =>
      prev.map((msg, i) => {
        if (msgKey(msg, i) !== key) return msg;
        const list = msg.reactions ? msg.reactions.map((x) => ({ ...x, users: [...x.users] })) : [];
        const r = list.find((x) => x.icon === icon);
        if (!r) list.push({ icon, users: [me] });
        else if (r.users.includes(me) || (username && r.users.includes(username)))
          r.users = r.users.filter((u) => u !== me && u !== username);
        else r.users = [...r.users, me];
        return {
          ...msg,
          reactions: list.filter((x) => x.users.length > 0),
        };
      }),
    );

    if (!demo && target.id && onReact) {
      void onReact(target.id, icon);
    }
  };

  const handlePinToggle = (target: ChatMessage, key: string) => {
    if (!target || target.deleted || target.status) return;
    const nextPinned = !target.pinned;
    patchByKey(key, { pinned: nextPinned });
    if (!demo && target.id && onPin) {
      void onPin(target.id, nextPinned);
    }
  };

  const handleFileSelect = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const chosen = e.target.files?.[0];
    e.target.value = "";
    if (!chosen) return;
    if (chosen.size > 20 * 1024 * 1024) {
      toast("Attachments must be smaller than 20 MB.", true);
      return;
    }

    if (demo) {
      setAttachment({
        name: chosen.name,
        type: chosen.type || "application/octet-stream",
        url: URL.createObjectURL(chosen),
      });
      return;
    }

    if (!token || !roomId) return;
    setUploadingFile(true);
    try {
      const formData = new FormData();
      formData.append("file", chosen);
      const res = await axios.post(
        `${API_ENDPOINT}/api/rooms/${roomId}/files`,
        formData,
        {
          headers: {
            Authorization: `Bearer ${token}`,
          },
        },
      );
      setAttachment({
        id: res.data?.id ? String(res.data.id) : undefined,
        name: res.data?.fileName || res.data?.name || chosen.name,
        type:
          res.data?.fileType ||
          res.data?.type ||
          chosen.type ||
          "application/octet-stream",
        url: res.data?.fileUrl || res.data?.url,
      });
    } catch (err) {
      toast(errorMessage(err), true);
    } finally {
      setUploadingFile(false);
    }
  };

  const filtered = messages
    .map((m, index) => ({ ...m, _key: msgKey(m, index) }))
    .filter(
      (m) =>
        (!query ||
          (!m.system &&
            m.message.toLowerCase().includes(query.toLowerCase()))) &&
        (!showPins || (m.pinned && !m.deleted)),
    );

  const onlineSample = demo ? ["sarah", "mia"] : [];
  const pinnedCount = messages.filter((m) => m.pinned && !m.deleted).length;

  return (
    <div className="chat-workspace">
      <aside className="chat-sidebar">
        <span className="eyebrow">ROOM CONVERSATIONS</span>
        <Button
          variant="ghost"
          className={!showPins ? "active" : ""}
          icon="chat"
          onClick={openConversationTab}
        >
          Team conversation
          {unreadCount > 0 ? (
            <span className="tab-count" style={{ background: "#2455d6", color: "#fff" }}>
              {unreadCount}
            </span>
          ) : (
            <span className="tab-count">
              {messages.filter((m) => !m.system).length}
            </span>
          )}
        </Button>
        <Button
          variant="ghost"
          className={showPins ? "active" : ""}
          icon="pin"
          onClick={openPinsTab}
        >
          Pinned messages
          {pinnedCount > 0 && <span className="tab-count">{pinnedCount}</span>}
        </Button>
        <div className="chat-sidebar-members">
          <span className="eyebrow">
            MEMBERS{demo ? " · SAMPLE PRESENCE" : ""}
          </span>
          {members.map((m, i) => (
            <div key={m.userId}>
              <span className="chat-member-avatar">
                <Avatar
                  name={m.fullName}
                  src={m.avatarUrl || undefined}
                  tone={i}
                  size="small"
                />
                {onlineSample.includes(m.username) && <i title="Active" />}
              </span>
              <span>{m.fullName}</span>
              {m.username === username && <small>you</small>}
            </div>
          ))}
        </div>
        <div className="chat-module-status">
          <div>
            <strong>End-to-End Encrypted</strong>
          </div>
          <p>
            <Icon name="check" size={12} />
            Live chat, replies, reactions, pins &amp; history active
          </p>
        </div>
      </aside>
      <section className="chat-main">
        <div className="chat-heading">
          <div>
            <strong>
              {showPins ? "Pinned messages" : "Team conversation"}
            </strong>
            <span>
              {demo ? (
                <StatusIndicator
                  state="local"
                  label="Sample conversation"
                  compact
                />
              ) : (
                <StatusIndicator
                  compact
                  state={
                    connection === "connected"
                      ? "connected"
                      : connection === "failed"
                        ? "failed"
                        : connection === "connecting"
                          ? "connecting"
                          : "reconnecting"
                  }
                  label={
                    connection === "connected"
                      ? "Connected · live delivery"
                      : connection === "failed"
                        ? "Connection rejected"
                        : undefined
                  }
                />
              )}
            </span>
          </div>
          <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
            {canPost && (
              <Button
                variant="secondary"
                icon="check"
                onClick={() => setShowTaskSuggestions(true)}
              >
                Đề xuất task
              </Button>
            )}
            <Button
              variant="secondary"
              icon="sparkles"
              onClick={() => setShowSummary(true)}
            >
              Tóm tắt chat
            </Button>
            <div className="search-input">
              <Icon name="search" size={15} />
              <Input
                placeholder="Find in this conversation…"
                aria-label="Search loaded chat messages"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
              />
            </div>
          </div>
        </div>
        {!demo && connection === "reconnecting" && (
          <div className="chat-banner warning" role="status">
            <Spinner size={12} />
            Connection lost. Reconnecting… Messages you send now will fail.
          </div>
        )}
        {!demo && connection === "failed" && (
          <div className="chat-banner error" role="alert">
            <Icon name="wifi-off" size={14} />
            The room connection was rejected. Messages can’t be delivered.
          </div>
        )}
        <div
          className="chat-timeline"
          ref={timelineRef}
          onScroll={handleTimelineScroll}
        >
          {!demo && hasMore && onLoadMore && !showPins && !query && (
            <div style={{ textAlign: "center", padding: "8px 0" }}>
              <Button
                variant="ghost"
                disabled={loadingMore}
                onClick={() => void onLoadMore()}
              >
                {loadingMore ? "Loading older messages…" : "Load older messages"}
              </Button>
            </div>
          )}
          <div className="chat-date-separator">
            <span>
              {demo ? "SAMPLE CONVERSATION · TODAY" : "CURRENT SESSION"}
            </span>
          </div>
          {!demo && (
            <div className="chat-module-note">
              <Icon name="info" size={14} />
              Room messages are encrypted in the browser with AES-256-GCM before
              leaving your device.
            </div>
          )}
          {filtered.map((m, i) => {
            if (m.system)
              return (
                <div className="chat-system" key={m._key}>
                  <Icon name="info" size={12} />
                  <span>{m.message}</span>
                  <time>{m.timestamp}</time>
                </div>
              );
            const prev = filtered[i - 1];
            const grouped =
              !!prev &&
              !prev.system &&
              prev.senderUsername === m.senderUsername &&
              !m.unreadBoundary &&
              !query &&
              !showPins;
            const own =
              (!!myUserId && m.senderId === myUserId) ||
              m.senderUsername === username ||
              m.senderUsername === displayName;
            const canDelete = (own || isOwner) && canPost && !!m.id;
            const { reply: replyText, body } = parseReply(m);
            const isImage = m.attachment?.type?.startsWith("image/");
            const isMissingAttachment = !m.deleted && !m.attachment && !!m.attachmentUrl;
            const hideAutoSharedText =
              isMissingAttachment && /^Shared\s+\S+/i.test(body.trim());
            return (
              <div key={m._key} data-msg-key={m._key}>
                {(m.unreadBoundary || m._key === firstUnreadKey) &&
                  !query &&
                  !showPins && (
                    <div
                      className="chat-unread-divider"
                      style={{ cursor: "pointer" }}
                      onClick={() => scrollToBottom("smooth")}
                    >
                      <span>
                        {unreadCount > 0
                          ? `${unreadCount} tin nhắn chưa đọc`
                          : "TIN NHẮN CHƯA ĐỌC"}
                      </span>
                    </div>
                  )}
                <div
                  className={`chat-message ${grouped ? "grouped" : ""} ${selectedKey === m._key ? "selected" : ""} ${m.status ? `status-${m.status}` : ""} ${own ? "own" : ""}`}
                  style={
                    highlightedKey === m._key
                      ? {
                          background: "rgba(36, 85, 214, 0.12)",
                          borderRadius: 10,
                          transition: "background 0.4s ease",
                        }
                      : undefined
                  }
                  tabIndex={0}
                  onClick={(e) => {
                    if ((e.target as HTMLElement).closest("button,a")) return;
                    setSelectedKey(selectedKey === m._key ? null : m._key);
                  }}
                >
                  {grouped ? (
                    <span className="message-gutter">
                      <time>{m.timestamp}</time>
                    </span>
                  ) : (
                    <Avatar
                      name={nameFor(m.senderUsername)}
                      src={avatarFor(m.senderUsername, m.senderId)}
                      tone={i}
                    />
                  )}
                  <div className="message-content">
                    {!grouped && (
                      <div className="message-author">
                        <strong>{nameFor(m.senderUsername)}</strong>
                        {own && <span>you</span>}
                        <time>{m.timestamp}</time>
                        {m.pinned && !m.deleted && <Icon name="pin" size={12} />}
                      </div>
                    )}
                    {replyText && !m.deleted && (
                      <div className="message-reply-preview">
                        <Icon name="reply" size={13} />
                        {replyText}
                      </div>
                    )}
                    {!hideAutoSharedText && (
                      <p style={m.deleted ? { opacity: 0.6, fontStyle: "italic" } : undefined}>
                        {body}
                        {m.edited && !m.deleted && (
                          <em className="message-edited">(edited)</em>
                        )}
                      </p>
                    )}
                    {!m.deleted &&
                      m.attachment &&
                      (isImage ? (
                        <a
                          className="message-image"
                          href={m.attachment.url}
                          target="_blank"
                          rel="noreferrer"
                          onClick={(event) => {
                            if (!isProtectedUpload(m.attachment!.url)) return;
                            event.preventDefault();
                            void openProtectedFile(m.attachment!.url, token).catch((error) =>
                              toast(errorMessage(error), true),
                            );
                          }}
                        >
                          <ProtectedImage src={m.attachment.url} alt={m.attachment.name} />
                          <span>
                            <Icon name="image" size={12} />
                            {m.attachment.name}
                          </span>
                        </a>
                      ) : (
                        <DownloadLink
                          className="message-attachment"
                          href={m.attachment.url}
                          download={m.attachment.name}
                          onClick={(event) => {
                            if (!isProtectedUpload(m.attachment!.url)) return;
                            event.preventDefault();
                            void openProtectedFile(m.attachment!.url, token, m.attachment!.name).catch((error) =>
                              toast(errorMessage(error), true),
                            );
                          }}
                        >
                          <Icon name="paperclip" size={15} />
                          {m.attachment.name}
                          <Icon name="download" size={14} />
                        </DownloadLink>
                      ))}
                    {!m.deleted && !m.attachment && m.attachmentUrl && (
                      <span
                        className="message-edited"
                        style={{
                          display: "inline-flex",
                          alignItems: "center",
                          gap: 6,
                          marginTop: 4,
                          padding: "6px 10px",
                          borderRadius: 8,
                          background: "rgba(180, 71, 63, 0.08)",
                          color: "#b4473f",
                          fontStyle: "normal",
                        }}
                      >
                        <Icon name="alert" size={12} />
                        File không tồn tại
                      </span>
                    )}
                    {!m.deleted && m.reactions?.length ? (
                      <div className="message-reactions">
                        {m.reactions.map((r) => {
                          const me = displayName || username || "alex";
                          return (
                            <button
                              type="button"
                              key={r.icon}
                              className={`reaction ${r.users.includes(me) || (username && r.users.includes(username)) ? "mine" : ""}`}
                              aria-label={`${REACTIONS.find((x) => x.icon === r.icon)?.label || "Reaction"}, ${r.users.length}`}
                              disabled={!canPost}
                              onClick={() => toggleReaction(m, m._key, r.icon)}
                            >
                              <Icon name={r.icon} size={12} />
                              {r.users.length}
                            </button>
                          );
                        })}
                      </div>
                    ) : null}
                    {m.status === "sending" && (
                      <span className="message-status">
                        <Spinner size={9} />
                        Sending…
                      </span>
                    )}
                    {m.status === "failed" && (
                      <span className="message-status failed">
                        <Icon name="alert" size={12} />
                        Not sent.
                        <button
                          type="button"
                          onClick={() => {
                            const cid =
                              m.clientMessageId || crypto.randomUUID();
                            patchByKey(m._key, {
                              status: "sending",
                              clientMessageId: cid,
                            });
                            void deliver(cid, m.message, {
                              replyToId: m.replyToId,
                              attachmentFileId: m.attachment?.id,
                            });
                          }}
                        >
                          Retry
                        </button>
                        <button
                          type="button"
                          onClick={() =>
                            setMessages((list) =>
                              list.filter((item, idx) => msgKey(item, idx) !== m._key),
                            )
                          }
                        >
                          Discard
                        </button>
                      </span>
                    )}
                  </div>
                  {!m.status && !m.deleted && (
                    <div className="message-actions">
                      {canPost && (
                        <IconButton
                          icon="reply"
                          label="Reply to message"
                          onClick={() => setReply(m)}
                        />
                      )}
                      <div className="reaction-picker-wrap">
                        <IconButton
                          icon="heart"
                          label="React to message"
                          disabled={!canPost}
                          onClick={() =>
                            setReactingKey(reactingKey === m._key ? null : m._key)
                          }
                        />
                        {reactingKey === m._key && (
                          <div className="reaction-picker" role="menu">
                            {REACTIONS.map((r) => (
                              <IconButton
                                key={r.icon}
                                icon={r.icon}
                                label={r.label}
                                onClick={() => {
                                  toggleReaction(m, m._key, r.icon);
                                  setReactingKey(null);
                                }}
                              />
                            ))}
                          </div>
                        )}
                      </div>
                      <IconButton
                        icon="pin"
                        label={m.pinned ? "Unpin message" : "Pin message"}
                        disabled={!canPost}
                        onClick={() => handlePinToggle(m, m._key)}
                      />
                      {own && canPost && !!m.id && (
                        <IconButton
                          icon="edit"
                          label="Edit message"
                          onClick={() => {
                            setEditingKey(m._key);
                            setText(m.message);
                          }}
                        />
                      )}
                      {canDelete && (
                        <IconButton
                          icon="trash"
                          label="Delete message"
                          onClick={() => setDeletingTarget(m)}
                        />
                      )}
                    </div>
                  )}
                </div>
              </div>
            );
          })}
          {!filtered.some((m) => !m.system) && (
            <EmptyState
              icon="chat"
              title={
                showPins
                  ? "Nothing pinned yet"
                  : query
                    ? "No matching messages"
                    : "Start the conversation"
              }
              description={
                showPins
                  ? "Keep important messages within easy reach."
                  : query
                    ? "Only messages loaded in this session are searchable."
                    : "Good ideas often begin with a simple hello."
              }
            />
          )}
          <div ref={bottom} />
        </div>
        {unreadCount > 0 && (
          <div
            style={{
              display: "flex",
              justifyContent: "center",
              padding: "6px 12px 0",
              position: "relative",
              zIndex: 5,
            }}
          >
            <Button
              variant="primary"
              style={{
                borderRadius: 999,
                padding: "6px 14px",
                fontSize: 12,
                boxShadow: "0 4px 14px rgba(36, 85, 214, 0.28)",
              }}
              onClick={scrollToUnread}
            >
              Xem {unreadCount} tin nhắn chưa đọc{" "}
              {unreadDirection === "up" ? "↑" : "↓"}
            </Button>
          </div>
        )}
        <div className="chat-composer-area">
          {!canPost ? (
            <div className="composer-readonly">
              <Icon name="eye" size={14} />
              You have view-only access to this conversation.
            </div>
          ) : (
            <>
              {reply && (
                <div className="composer-context reply">
                  <Icon name="reply" size={14} />
                  <span>
                    Replying to <strong>{nameFor(reply.senderUsername)}</strong>
                    <small>{parseReply(reply).body.slice(0, 90)}</small>
                  </span>
                  <IconButton
                    icon="close"
                    label="Cancel reply"
                    onClick={() => setReply(null)}
                  />
                </div>
              )}
              {editingKey !== null && (
                <div className="composer-context">
                  <Icon name="edit" size={14} />
                  <span>Editing message</span>
                  <Button
                    variant="ghost"
                    onClick={() => {
                      setEditingKey(null);
                      setText("");
                    }}
                  >
                    Cancel
                  </Button>
                </div>
              )}
              {attachment && (
                <div className="composer-attachment">
                  {attachment.type.startsWith("image/") ? (
                    <ProtectedImage src={attachment.url} alt="" />
                  ) : (
                    <span className="composer-file-icon">
                      <Icon name="file" size={18} />
                    </span>
                  )}
                  <span>
                    <strong>{attachment.name}</strong>
                    <small>
                      {demo ? "Local attachment" : "Uploaded attachment"}
                    </small>
                  </span>
                  <IconButton
                    icon="close"
                    label="Remove attachment"
                    onClick={() => {
                      if (demo) URL.revokeObjectURL(attachment.url);
                      setAttachment(undefined);
                    }}
                  />
                </div>
              )}
              <div className={`chat-composer ${!live ? "disabled" : ""}`}>
                <Textarea
                  aria-label="Message"
                  placeholder={
                    !live
                      ? "Reconnect to send messages…"
                      : demo
                        ? "Message your team… (local demo)"
                        : "Message this room…"
                  }
                  rows={2}
                  value={text}
                  onChange={(e) => {
                    const val = e.target.value;
                    setText(val);
                    setMention(val.endsWith("@"));
                    notifyTyping(val.trim().length > 0);
                  }}
                  onKeyDown={(e) => {
                    if (e.key === "Enter" && !e.shiftKey) {
                      e.preventDefault();
                      send();
                    }
                    if (e.key === "Escape") {
                      setReply(null);
                      setMention(false);
                    }
                  }}
                />
                <div className="composer-tools">
                  <IconButton
                    icon="paperclip"
                    label={uploadingFile ? "Uploading…" : "Attach file"}
                    disabled={!live || uploadingFile}
                    onClick={() => file.current?.click()}
                  />
                  <IconButton
                    icon="at"
                    label="Mention a member"
                    onClick={() => setMention(!mention)}
                  />
                  <span>Enter to send · Shift + Enter for a new line</span>
                  <Button
                    variant="primary"
                    icon="send"
                    disabled={
                      !live || uploadingFile || (!text.trim() && !attachment)
                    }
                    onClick={send}
                  >
                    {editingKey !== null ? "Save edit" : "Send"}
                  </Button>
                </div>
              </div>
              {mention && (
                <div className="mention-menu">
                  <Button
                    variant="ghost"
                    key="__mention_all__"
                    onClick={() => {
                      setText(
                        (prev) =>
                          `${prev.endsWith("@") ? prev.slice(0, -1) : prev} @all `,
                      );
                      setMention(false);
                    }}
                  >
                    Tất cả mọi người
                    <small>@all</small>
                  </Button>
                  {members.map((m) => (
                    <Button
                      variant="ghost"
                      key={m.userId}
                      onClick={() => {
                        setText(
                          (prev) =>
                            `${prev.endsWith("@") ? prev.slice(0, -1) : prev} @${m.username} `,
                        );
                        setMention(false);
                      }}
                    >
                      {m.fullName}
                      <small>@{m.username}</small>
                    </Button>
                  ))}
                </div>
              )}
              <Input
                className="sr-only"
                type="file"
                ref={file}
                tabIndex={-1}
                onChange={handleFileSelect}
              />
              {typingUsers.length > 0 && (
                <span className="typing-status">
                  {typingUsers.join(", ")}{" "}
                  {typingUsers.length === 1 ? "is" : "are"} typing…
                </span>
              )}
            </>
          )}
        </div>
      </section>
      {deletingTarget && (
        <Confirm
          title="Delete this message?"
          description="This message will be marked as deleted for everyone in the room."
          confirmLabel="Delete message"
          onClose={() => setDeletingTarget(null)}
          onConfirm={() => {
            const target = deletingTarget;
            const targetKey = msgKey(target);
            if (demo) {
              setMessages((prev) =>
                prev.filter((m, i) => msgKey(m, i) !== targetKey),
              );
            } else {
              const snapshot = { ...target };
              patchByKey(targetKey, {
                deleted: true,
                pinned: false,
                message: "[Tin nhắn đã bị xóa]",
                reactions: [],
                attachment: undefined,
                attachmentUrl: undefined,
              });
              if (target.id && onDelete) {
                void Promise.resolve(onDelete(target.id)).then((ok) => {
                  if (ok === false) {
                    patchByKey(targetKey, snapshot);
                  }
                });
              }
            }
            setDeletingTarget(null);
            setSelectedKey(null);
          }}
        />
      )}
      {showSummary && (
        <ChatSummaryDialog
          apiBase={API_ENDPOINT}
          roomId={roomId}
          token={token}
          demo={demo}
          loadedMessages={messages}
          onClose={() => setShowSummary(false)}
        />
      )}
      {showTaskSuggestions && (
        <ChatTaskSuggestionsDialog
          apiBase={API_ENDPOINT}
          roomId={roomId}
          token={token}
          demo={demo}
          myUserId={myUserId}
          loadedMessages={messages}
          onTasksCreated={(created) =>
            setTasks((prev) => {
              const existingIds = new Set(prev.map((t) => t.id));
              const fresh = created.filter((t) => !existingIds.has(t.id));
              return fresh.length ? [...fresh, ...prev] : prev;
            })
          }
          onClose={() => setShowTaskSuggestions(false)}
        />
      )}
    </div>
  );
}
