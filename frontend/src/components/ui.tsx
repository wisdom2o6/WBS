import {
  createContext,
  useContext,
  useEffect,
  useRef,
  useState,
  useId,
  useCallback,
} from "react";
import type {
  ButtonHTMLAttributes,
  ComponentProps,
  ReactNode,
  SelectHTMLAttributes,
  TextareaHTMLAttributes,
} from "react";
import { createPortal } from "react-dom";
import { Icon } from "./Icon";

export function Button({
  variant = "secondary",
  className = "",
  icon,
  loading = false,
  children,
  disabled,
  ...props
}: ButtonHTMLAttributes<HTMLButtonElement> & {
  variant?: "primary" | "secondary" | "ghost" | "danger";
  icon?: string;
  /** Shows an inline spinner, disables the button and announces busy state. */
  loading?: boolean;
}) {
  return (
    <button
      type="button"
      className={`btn btn-${variant} ${loading ? "is-loading" : ""} ${className}`}
      disabled={disabled || loading}
      aria-busy={loading || undefined}
      {...props}
    >
      {loading ? <Spinner /> : icon && <Icon name={icon} size={16} />}
      {children}
    </button>
  );
}
export function Spinner({ size = 14 }: { size?: number }) {
  return (
    <span
      className="spinner"
      style={{ width: size, height: size }}
      aria-hidden="true"
    />
  );
}
export function IconButton({
  icon,
  label,
  ...props
}: ButtonHTMLAttributes<HTMLButtonElement> & { icon: string; label: string }) {
  return (
    <Button
      {...props}
      className={`icon-button ${props.className || ""}`}
      variant="ghost"
      aria-label={label}
      title={label}
    >
      <Icon name={icon} />
    </Button>
  );
}
export function Input(props: ComponentProps<"input">) {
  return <input {...props} className={`input ${props.className || ""}`} />;
}
export function DownloadLink(props: ComponentProps<"a">) {
  return <a {...props} />;
}
export function Textarea(props: TextareaHTMLAttributes<HTMLTextAreaElement>) {
  return (
    <textarea
      {...props}
      className={`input textarea ${props.className || ""}`}
    />
  );
}
export function Select(props: SelectHTMLAttributes<HTMLSelectElement>) {
  return (
    <select {...props} className={`input select ${props.className || ""}`} />
  );
}
export function Heading({
  children,
  level = 2,
  className = "",
}: {
  children: ReactNode;
  level?: 1 | 2 | 3 | 4;
  className?: string;
}) {
  const Tag = `h${level}` as "h1" | "h2" | "h3" | "h4";
  return <Tag className={className}>{children}</Tag>;
}
export function Field({
  label,
  children,
  hint,
  error,
}: {
  label: string;
  children: ReactNode;
  hint?: string;
  error?: string;
}) {
  return (
    <label className={`field ${error ? "field-error" : ""}`}>
      <span>{label}</span>
      {children}
      {error ? (
        <small className="field-error-text" role="alert">
          <Icon name="alert" size={12} />
          {error}
        </small>
      ) : (
        hint && <small>{hint}</small>
      )}
    </label>
  );
}
export function Logo({ compact = false }: { compact?: boolean }) {
  return (
    <span className="brand">
      <svg
        width="30"
        height="30"
        viewBox="0 0 32 32"
        fill="none"
        aria-hidden="true"
      >
        <path
          d="M3 5h6v15l7-8 7 8V5h6v24h-6l-7-8-7 8H3V5Z"
          fill="currentColor"
        />
      </svg>
      {!compact && (
        <span>
          wbs<span className="brand-dot">.</span>
        </span>
      )}
    </span>
  );
}
export function resolveAvatarUrl(
  name: string | undefined | null,
  members: Array<{
    fullName?: string;
    username?: string;
    email?: string;
    avatarUrl?: string | null;
  }>,
  currentUser?: {
    fullName?: string;
    username?: string;
    email?: string;
    avatarUrl?: string | null;
  } | null,
): string | undefined {
  const key = (name || "").trim().toLowerCase();
  if (!key) return undefined;
  const matched = members.find(
    (m) =>
      m.fullName?.trim().toLowerCase() === key ||
      m.username?.trim().toLowerCase() === key ||
      m.email?.trim().toLowerCase() === key,
  );
  if (matched?.avatarUrl?.trim()) return matched.avatarUrl.trim();
  if (
    currentUser?.avatarUrl?.trim() &&
    (key === "you" ||
      currentUser.fullName?.trim().toLowerCase() === key ||
      currentUser.username?.trim().toLowerCase() === key ||
      currentUser.email?.trim().toLowerCase() === key)
  ) {
    return currentUser.avatarUrl.trim();
  }
  return undefined;
}
export function Avatar({
  name,
  tone = 0,
  size = "",
  src,
}: {
  name: string;
  tone?: number;
  size?: string;
  src?: string;
}) {
  const normalizedSrc = src?.trim() || "";
  const [failedSrc, setFailedSrc] = useState("");
  const showImage = Boolean(normalizedSrc) && failedSrc !== normalizedSrc;
  const safeTone = Math.abs(tone) % 5;
  const initials =
    name
      .trim()
      .split(/\s+/)
      .filter(Boolean)
      .map((n) => n[0])
      .slice(0, 2)
      .join("")
      .toUpperCase() || "?";
  return (
    <span className={`avatar avatar-${safeTone} ${size}`} title={name}>
      {showImage ? (
        <img
          src={normalizedSrc}
          alt=""
          className="avatar-image"
          referrerPolicy="no-referrer"
          onError={() => setFailedSrc(normalizedSrc)}
        />
      ) : (
        initials
      )}
    </span>
  );
}
export function Avatars({
  names,
  items,
  limit = 3,
}: {
  names?: string[];
  items?: { fullName: string; avatarUrl?: string | null }[];
  limit?: number;
}) {
  const list = items
    ? items.map((m) => ({ name: m.fullName, src: m.avatarUrl || undefined }))
    : (names || []).map((name) => ({ name, src: undefined }));
  return (
    <span className="avatar-stack">
      {list.slice(0, limit).map((item, i) => (
        <Avatar
          key={`${item.name}-${i}`}
          name={item.name}
          src={item.src}
          tone={i}
          size="small"
        />
      ))}
      {list.length > limit && (
        <span className="avatar small">+{list.length - limit}</span>
      )}
    </span>
  );
}
export function Badge({
  children,
  tone = "",
}: {
  children: ReactNode;
  tone?: string;
}) {
  return <span className={`badge ${tone}`}>{children}</span>;
}
export function EmptyState({
  icon = "folder",
  title,
  description,
  action,
}: {
  icon?: string;
  title: string;
  description: string;
  action?: ReactNode;
}) {
  return (
    <div className="empty-state">
      <span className="empty-icon">
        <Icon name={icon} size={26} />
      </span>
      <Heading level={3}>{title}</Heading>
      <p>{description}</p>
      {action}
    </div>
  );
}
export function Notice({
  children,
  tone = "",
}: {
  children: ReactNode;
  tone?: string;
}) {
  return (
    <div
      className={`notice ${tone}`}
      role={tone === "error" ? "alert" : "status"}
    >
      <Icon name={tone === "error" ? "info" : "shield"} size={16} />
      <div>{children}</div>
    </div>
  );
}
export function Skeleton() {
  return (
    <div className="skeleton-stack" aria-label="Loading" role="status">
      {[0, 1, 2].map((i) => (
        <div key={i} className="skeleton" />
      ))}
    </div>
  );
}
export function Modal({
  title,
  children,
  onClose,
  wide = false,
}: {
  title: string;
  children: ReactNode;
  onClose: () => void;
  wide?: boolean;
}) {
  const ref = useRef<HTMLDivElement>(null);
  const id = useId();
  const closeRef = useRef(onClose);
  useEffect(() => {
    closeRef.current = onClose;
  }, [onClose]);
  useEffect(() => {
    const previous = document.activeElement as HTMLElement | null;
    const oldOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    const panel = ref.current;
    const items = () =>
      Array.from(
        panel?.querySelectorAll<HTMLElement>(
          'button:not(:disabled), input, textarea, select, a[href], [tabindex="0"]',
        ) || [],
      );
    (
      panel?.querySelector<HTMLElement>(
        'input:not([type="checkbox"]), textarea',
      ) || items()[0]
    )?.focus();
    const key = (e: KeyboardEvent) => {
      if (e.key === "Escape") closeRef.current();
      if (e.key === "Tab") {
        const focusable = items(),
          first = focusable[0],
          last = focusable.at(-1);
        if (e.shiftKey && document.activeElement === first) {
          e.preventDefault();
          last?.focus();
        } else if (!e.shiftKey && document.activeElement === last) {
          e.preventDefault();
          first?.focus();
        }
      }
    };
    document.addEventListener("keydown", key);
    return () => {
      document.removeEventListener("keydown", key);
      document.body.style.overflow = oldOverflow;
      previous?.focus();
    };
  }, []);
  return createPortal(
    <div
      className="modal-backdrop"
      onMouseDown={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div
        className={`modal ${wide ? "wide" : ""}`}
        role="dialog"
        aria-modal="true"
        aria-labelledby={id}
        ref={ref}
      >
        <div className="modal-header">
          <Heading level={3}>
            <span id={id}>{title}</span>
          </Heading>
          <IconButton icon="close" label="Close dialog" onClick={onClose} />
        </div>
        <div className="modal-body">{children}</div>
      </div>
    </div>,
    document.body,
  );
}
export function Dropdown({
  label,
  children,
  ariaLabel,
  align = "right",
  className = "",
  menuClassName = "",
}: {
  label: ReactNode;
  children: ReactNode;
  ariaLabel?: string;
  align?: "left" | "right";
  className?: string;
  menuClassName?: string;
}) {
  const [open, setOpen] = useState(false);
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const close = (e: MouseEvent) => {
      if (!ref.current?.contains(e.target as Node)) setOpen(false);
    };
    const key = (e: KeyboardEvent) => {
      if (e.key === "Escape") setOpen(false);
    };
    document.addEventListener("click", close);
    document.addEventListener("keydown", key);
    return () => {
      document.removeEventListener("click", close);
      document.removeEventListener("keydown", key);
    };
  }, []);
  return (
    <div className={`dropdown ${className}`} ref={ref}>
      <Button
        variant="ghost"
        className="dropdown-trigger"
        aria-expanded={open}
        aria-haspopup="menu"
        aria-label={ariaLabel}
        title={ariaLabel}
        onClick={() => setOpen(!open)}
      >
        {label}
      </Button>
      {open && (
        <div
          className={`dropdown-menu align-${align} ${menuClassName}`}
          role="menu"
          onClick={() => setOpen(false)}
        >
          {children}
        </div>
      )}
    </div>
  );
}
export type ToastTone = "success" | "error" | "warning" | "info";
const toastIcons: Record<ToastTone, string> = {
  success: "check",
  error: "alert",
  warning: "alert",
  info: "info",
};
// The second argument keeps the original boolean "error" signature working.
const ToastContext = createContext<
  (message: string, tone?: boolean | ToastTone) => void
>(() => {});
export const useToast = () => useContext(ToastContext);
export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<
    { id: string; message: string; tone: ToastTone }[]
  >([]);
  const timers = useRef<ReturnType<typeof setTimeout>[]>([]);
  useEffect(() => () => timers.current.forEach(clearTimeout), []);
  const notify = useCallback((message: string, tone: boolean | ToastTone = false) => {
    const id = crypto.randomUUID();
    const resolved: ToastTone =
      tone === true ? "error" : tone === false ? "success" : tone;
    setToasts((prev) => [...prev, { id, message, tone: resolved }]);
    timers.current.push(
      setTimeout(
        () => setToasts((prev) => prev.filter((t) => t.id !== id)),
        5000,
      ),
    );
  }, []);
  return (
    <ToastContext.Provider value={notify}>
      {children}
      <div className="toast-stack" aria-live="polite">
        {toasts.map((t) => (
          <div
            className={`toast ${t.tone}`}
            key={t.id}
            role={t.tone === "error" ? "alert" : "status"}
          >
            <Icon name={toastIcons[t.tone]} size={18} />
            <span>{t.message}</span>
            <IconButton
              icon="close"
              label="Dismiss notification"
              onClick={() =>
                setToasts((prev) => prev.filter((x) => x.id !== t.id))
              }
            />
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  );
}
export function Confirm({
  title,
  description,
  onConfirm,
  onClose,
  confirmLabel = "Delete",
  tone = "danger",
  requireText,
  children,
}: {
  title: string;
  description: string;
  onConfirm: () => void | Promise<void>;
  onClose: () => void;
  confirmLabel?: string;
  tone?: "danger" | "primary";
  /** When set, the user must type this value before confirming. */
  requireText?: string;
  children?: ReactNode;
}) {
  const [typed, setTyped] = useState("");
  const [busy, setBusy] = useState(false);
  const blocked = !!requireText && typed.trim() !== requireText;
  return (
    <Modal title={title} onClose={onClose}>
      <div className="confirm-dialog">
        {tone === "danger" && (
          <span className="confirm-icon">
            <Icon name="alert" size={18} />
          </span>
        )}
        <p className="muted">{description}</p>
      </div>
      {children}
      {requireText && (
        <Field label={`Type “${requireText}” to confirm`}>
          <Input
            value={typed}
            onChange={(e) => setTyped(e.target.value)}
            aria-label="Confirmation text"
          />
        </Field>
      )}
      <div className="modal-actions">
        <Button onClick={onClose}>Cancel</Button>
        <Button
          variant={tone}
          disabled={blocked}
          loading={busy}
          onClick={async () => {
            setBusy(true);
            try {
              await onConfirm();
            } finally {
              setBusy(false);
            }
          }}
        >
          {confirmLabel}
        </Button>
      </div>
    </Modal>
  );
}

export function ContextMenu({
  children,
  actions,
}: {
  children: ReactNode;
  actions: ReactNode;
}) {
  const [position, setPosition] = useState<{ x: number; y: number } | null>(
    null,
  );
  const menu = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!position) return;
    menu.current?.querySelector<HTMLElement>("button, a")?.focus();
    const close = (event: MouseEvent) => {
      if (!menu.current?.contains(event.target as Node)) setPosition(null);
    };
    const key = (event: KeyboardEvent) => {
      if (event.key === "Escape") setPosition(null);
      if (event.key === "ArrowDown" || event.key === "ArrowUp") {
        event.preventDefault();
        const items = Array.from(
          menu.current?.querySelectorAll<HTMLElement>("button, a") || [],
        );
        const index = items.indexOf(document.activeElement as HTMLElement);
        items[
          (index + (event.key === "ArrowDown" ? 1 : -1) + items.length) %
            items.length
        ]?.focus();
      }
    };
    document.addEventListener("mousedown", close);
    document.addEventListener("keydown", key);
    return () => {
      document.removeEventListener("mousedown", close);
      document.removeEventListener("keydown", key);
    };
  }, [position]);
  return (
    <div
      className="context-menu-target"
      onContextMenu={(event) => {
        event.preventDefault();
        setPosition({
          x: Math.min(event.clientX, window.innerWidth - 230),
          y: Math.min(event.clientY, window.innerHeight - 160),
        });
      }}
      onKeyDown={(event) => {
        if (event.shiftKey && event.key === "F10") {
          event.preventDefault();
          const rect = event.currentTarget.getBoundingClientRect();
          setPosition({
            x: Math.min(rect.x + 20, window.innerWidth - 230),
            y: Math.min(rect.y + 30, window.innerHeight - 160),
          });
        }
      }}
    >
      {children}
      {position &&
        createPortal(
          <div
            ref={menu}
            role="menu"
            className="context-menu"
            style={{ left: position.x, top: position.y }}
            onClick={() => setPosition(null)}
          >
            {actions}
          </div>,
          document.body,
        )}
    </div>
  );
}
