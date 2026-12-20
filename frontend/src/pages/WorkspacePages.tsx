import { useEffect, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { useAuth } from "../context/AuthContext";
import { useWorkspace } from "../context/WorkspaceContext";
import {
  Avatar,
  Button,
  Confirm,
  EmptyState,
  Field,
  Heading,
  IconButton,
  Input,
  Modal,
  Notice,
  Select,
  Textarea,
  resolveAvatarUrl,
  useToast,
} from "../components/ui";
import {
  PermissionNote,
  RoleBadge,
  SearchField,
  roleLabel,
} from "../components/patterns";
import { roleDescriptions } from "../services/permissions";
import { Icon } from "../components/Icon";
import { errorMessage, projectMemberService, workspaceService } from "../services/workspace";
import { notificationService, taskService } from "../services/notificationsAndTasks";
import type { Member, Task } from "../types/workspace";

const API_BASE = (
  import.meta.env.VITE_API_URL || "https://wbs-s6f8.onrender.com"
).replace(/\/$/, "");

function getAuthToken(): string {
  const direct =
    localStorage.getItem("accessToken") ||
    sessionStorage.getItem("accessToken") ||
    localStorage.getItem("token") ||
    sessionStorage.getItem("token") ||
    localStorage.getItem("wbs_token") ||
    localStorage.getItem("auth_token");
  if (direct) return direct;
  for (let i = 0; i < localStorage.length; i++) {
    const key = localStorage.key(i);
    if (!key) continue;
    const val = localStorage.getItem(key) || "";
    if (val.startsWith("eyJ")) return val;
    try {
      const parsed = JSON.parse(val);
      if (typeof parsed?.token === "string") return parsed.token;
      if (typeof parsed?.accessToken === "string") return parsed.accessToken;
    } catch {
      // ignore non-JSON storage values
    }
  }
  return "";
}

async function projectMemberRequest<T = unknown>(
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
      // ignore empty error body
    }
    throw new Error(msg);
  }
  if (res.status === 204) return undefined as T;
  return res.json();
}

export function Members() {
  const {
    members,
    setMembers,
    addMember,
    demo,
    can,
    role,
    workspace,
  } = useWorkspace();
  const { user } = useAuth();
  const [params, setParams] = useSearchParams();
  const [query, setQuery] = useState("");
  const [roleFilter, setRoleFilter] = useState("ALL");
  const [inviting, setInviting] = useState(params.has("invite"));
  const [email, setEmail] = useState("");
  const [inviteRole, setInviteRole] = useState<Member["role"]>("MEMBER");
  const [error, setError] = useState("");
  const [emailError, setEmailError] = useState("");
  const [busy, setBusy] = useState(false);
  const [removing, setRemoving] = useState<Member | null>(null);
  const [leaving, setLeaving] = useState(false);
  const [assigningMember, setAssigningMember] = useState<Member | null>(null);
  const [roleSaving, setRoleSaving] = useState<string | null>(null);
  const toast = useToast();
  const me = demo ? "alex" : user?.username;
  const group = (r: Member["role"]) =>
    r === "ADMIN" ? "OWNER" : r === "EDITOR" ? "MEMBER" : r;
  const filtered = members.filter(
    (m) =>
      `${m.fullName} ${m.email} ${m.username}`
        .toLowerCase()
        .includes(query.toLowerCase()) &&
      (roleFilter === "ALL" || group(m.role) === roleFilter),
  );
  const count = (r: string) =>
    r === "ALL" ? members.length : members.filter((m) => group(m.role) === r).length;
  const closeInvite = () => {
    setInviting(false);
    setEmail("");
    setError("");
    setEmailError("");
    if (params.has("invite")) setParams({});
  };
  return (
    <div className="page members-page">
      <div className="page-heading">
        <div>
          <div className="eyebrow">GREAT WORK IS A TEAM EFFORT</div>
          <Heading level={1}>
            Your people<span className="blue-text">.</span>
          </Heading>
          <p>
            The people who make {workspace?.name || "your workspace"} what it
            is.
          </p>
        </div>
        {can.manageMembers && workspace && (
          <Button
            variant="primary"
            icon="plus"
            onClick={() => setInviting(true)}
          >
            {demo ? "Invite member" : "Add existing user"}
          </Button>
        )}
      </div>
      {can.manageMembers ? (
        <Notice>
          {demo
            ? "Sample members. Invitations, role changes and removals affect this demo session only; no email is sent."
            : "Sau khi thêm thành viên vào Workspace, bấm nút Phân công ở từng thành viên để cấp quyền (Member hoặc Viewer) trong từng Project."}
        </Notice>
      ) : (
        <PermissionNote role={role}>
          Only workspace owners can invite, remove or change the role of
          members. You can view who belongs to this workspace.
        </PermissionNote>
      )}
      <div className="members-layout">
        <div className="members-main">
          <div className="list-toolbar">
            <SearchField
              value={query}
              onChange={setQuery}
              placeholder="Search by name or email…"
              label="Search members"
            />
            <div className="segmented" role="tablist" aria-label="Filter by role">
              {["ALL", "OWNER", "MEMBER", "VIEWER"].map((r) => (
                <button
                  key={r}
                  type="button"
                  role="tab"
                  aria-selected={roleFilter === r}
                  className={roleFilter === r ? "active" : ""}
                  onClick={() => setRoleFilter(r)}
                >
                  {r === "ALL" ? "All" : roleLabel(r as Member["role"])}
                  <span>{count(r)}</span>
                </button>
              ))}
            </div>
          </div>
          <div className="members-table table-panel">
            <div className="members-table-head">
              <span>MEMBER</span>
              <span>ROLE</span>
              <span>JOINED</span>
              <span />
            </div>
            {filtered.map((m, i) => {
              const self = m.username === me;
              const editable =
                can.manageMembers && m.role !== "OWNER" && !self;
              const assignable =
                can.manageMembers && !demo && m.role !== "OWNER" && !self && !!workspace;
              return (
                <div className="members-table-row" key={m.userId}>
                  <div className="member-name">
                    <Avatar name={m.fullName} tone={i} src={m.avatarUrl} />
                    <span>
                      <strong>
                        {m.fullName}
                        {self && <em className="you-tag">You</em>}
                      </strong>
                      <small>{m.email}</small>
                    </span>
                  </div>
                  {editable ? (
                    <Select
                      aria-label={`Role for ${m.fullName}`}
                      value={group(m.role)}
                      disabled={roleSaving === m.userId}
                      onChange={async (e) => {
                        const nextRole = e.target.value as "MEMBER" | "VIEWER";
                        setRoleSaving(m.userId);
                        try {
                          if (!demo && workspace) {
                            await workspaceService.changeMemberRole(workspace.id, m.userId, nextRole);
                          }
                          setMembers((prev) =>
                            prev.map((member) => member.userId === m.userId
                              ? { ...member, role: nextRole }
                              : member),
                          );
                          toast(`${m.fullName} is now ${roleLabel(nextRole).toLowerCase()}.`);
                        } catch (err) {
                          toast(errorMessage(err), true);
                        } finally {
                          setRoleSaving(null);
                        }
                      }}
                    >
                      <option value="MEMBER">Member</option>
                      <option value="VIEWER">Viewer</option>
                    </Select>
                  ) : (
                    <span>
                      <RoleBadge role={m.role} />
                    </span>
                  )}
                  <span className="muted small-text">
                    {m.joinedAt
                      ? new Date(m.joinedAt).toLocaleDateString("en", {
                          month: "short",
                          day: "numeric",
                          year: "numeric",
                        })
                      : "—"}
                  </span>
                  {self ? (
                    <Button variant="ghost" onClick={() => setLeaving(true)}>
                      Leave
                    </Button>
                  ) : editable || assignable ? (
                    <div style={{ display: "inline-flex", alignItems: "center", gap: 6 }}>
                      {assignable && (
                        <Button onClick={() => setAssigningMember(m)}>
                          Phân công
                        </Button>
                      )}
                      {editable && (
                        <IconButton
                          icon="trash"
                          label={`Remove ${m.fullName}`}
                          onClick={() => setRemoving(m)}
                        />
                      )}
                    </div>
                  ) : (
                    <span />
                  )}
                </div>
              );
            })}
            {!filtered.length && (
              <div className="members-empty">
                <EmptyState
                  icon="users"
                  title="No members found"
                  description="Try another name, email address or role."
                  action={
                    <Button
                      onClick={() => {
                        setQuery("");
                        setRoleFilter("ALL");
                      }}
                    >
                      Clear filters
                    </Button>
                  }
                />
              </div>
            )}
          </div>
        </div>
        <aside className="roles-panel" aria-label="Roles and permissions">
          <span className="eyebrow">ROLES & PERMISSIONS</span>
          {(["OWNER", "MEMBER", "VIEWER"] as const).map((r) => (
            <div
              key={r}
              className={`role-card ${group(role) === r ? "current" : ""}`}
            >
              <div>
                <RoleBadge role={r} />
                {group(role) === r && <small>Your role</small>}
              </div>
              <strong>{roleDescriptions[r].summary}</strong>
              <ul>
                {roleDescriptions[r].abilities.map((a) => (
                  <li key={a} className={a.startsWith("Cannot") ? "denied" : ""}>
                    <Icon name={a.startsWith("Cannot") ? "close" : "check"} size={12} />
                    {a}
                  </li>
                ))}
              </ul>
            </div>
          ))}
        </aside>
      </div>
      {inviting && can.manageMembers && (
        <Modal
          title={demo ? "Invite a member" : "Add an existing WBS user"}
          onClose={closeInvite}
        >
          <form
            className="form-stack"
            noValidate
            onSubmit={async (e) => {
              e.preventDefault();
              const value = email.trim();
              if (!value) {
                setEmailError("Enter an email address.");
                return;
              }
              if (demo && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)) {
                setEmailError("Enter a valid email address.");
                return;
              }
              if (members.some((m) => m.email === value || m.username === value)) {
                setEmailError("This person is already a member.");
                return;
              }
              setBusy(true);
              setError("");
              try {
                await addMember(value, demo ? inviteRole : "MEMBER");
                closeInvite();
              } catch (err) {
                setError(errorMessage(err));
              } finally {
                setBusy(false);
              }
            }}
          >
            <p className="dialog-intro">
              {demo
                ? "Add a teammate to Studio North and choose what they can do."
                : "Enter the username or email of someone who already has a WBS account."}
            </p>
            {error && <Notice tone="error">{error}</Notice>}
            <Field
              label={demo ? "Email address" : "Username or email"}
              error={emailError}
            >
              <Input
                autoFocus
                type={demo ? "email" : "text"}
                value={email}
                aria-invalid={!!emailError}
                onChange={(e) => {
                  setEmail(e.target.value);
                  if (emailError) setEmailError("");
                }}
                placeholder="teammate@company.com"
              />
            </Field>
            <Field
              label="Role"
              hint={roleDescriptions[inviteRole === "VIEWER" ? "VIEWER" : "MEMBER"].summary}
            >
              <div className="role-picker" role="radiogroup" aria-label="Role">
                {(["MEMBER", "VIEWER"] as const).map((r) => (
                  <button
                    type="button"
                    key={r}
                    role="radio"
                    aria-checked={inviteRole === r}
                    className={inviteRole === r ? "active" : ""}
                    onClick={() => setInviteRole(r)}
                  >
                    <Icon name={r === "VIEWER" ? "eye" : "users"} size={15} />
                    <span>
                      <strong>{roleLabel(r)}</strong>
                      <small>{roleDescriptions[r].summary}</small>
                    </span>
                  </button>
                ))}
              </div>
            </Field>
            <Notice>
              {demo
                ? "No email is sent. The person is added to this demo session only."
                : "An existing WBS user is added immediately. You can also assign project and room-specific roles."}
            </Notice>
            <div className="modal-actions">
              <Button onClick={closeInvite}>Cancel</Button>
              <Button type="submit" variant="primary" loading={busy}>
                {busy ? "Adding…" : "Add member"}
              </Button>
            </div>
          </form>
        </Modal>
      )}
      {removing && (
        <Confirm
          title={`Remove ${removing.fullName}?`}
          description={`${removing.fullName} will lose access to ${workspace?.name || "this workspace"}, its projects and rooms. In the demo this affects this session only.`}
          confirmLabel="Remove member"
          onClose={() => setRemoving(null)}
          onConfirm={async () => {
            try {
              if (!demo && workspace) {
                await workspaceService.removeMember(workspace.id, removing.userId);
              }
              setMembers((prev) => prev.filter((m) => m.userId !== removing.userId));
              toast(`${removing.fullName} was removed from the workspace.`);
              setRemoving(null);
            } catch (err) {
              toast(errorMessage(err), true);
            }
          }}
        />
      )}
      {leaving && workspace && (
        <Confirm
          title={`Leave ${workspace.name}?`}
          description="You will lose access to this workspace and its inherited projects and rooms. A workspace's last owner must transfer ownership first."
          confirmLabel="Leave workspace"
          onClose={() => setLeaving(false)}
          onConfirm={async () => {
            try {
              if (!demo) await workspaceService.leaveWorkspace(workspace.id);
              setMembers((prev) => prev.filter((member) => member.username !== me));
              setLeaving(false);
              toast("You left the workspace.");
            } catch (err) {
              toast(errorMessage(err), true);
            }
          }}
        />
      )}
      {assigningMember && (
        <MemberProjectAssignModal
          member={assigningMember}
          projects={workspace?.projects || []}
          onClose={() => setAssigningMember(null)}
        />
      )}
    </div>
  );
}

interface WorkspaceProjectSummary {
  id: string;
  name: string;
  description?: string;
  rooms?: { id: string; name: string }[];
}

function MemberProjectAssignModal({
  member,
  projects,
  onClose,
}: {
  member: Member;
  projects: WorkspaceProjectSummary[];
  onClose: () => void;
}) {
  const toast = useToast();
  const [assignments, setAssignments] = useState<
    Record<string, "OWNER" | "MEMBER" | "VIEWER">
  >({});
  const [selectedProjectId, setSelectedProjectId] = useState("");
  const [assignRole, setAssignRole] = useState<"OWNER" | "MEMBER" | "VIEWER">("MEMBER");
  const [loadingInit, setLoadingInit] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const loadAssignments = async () => {
    setLoadingInit(true);
    setError("");
    try {
      const results = await Promise.all(
        projects.map(async (p) => {
          const list = await projectMemberRequest<
            { userId: string; role?: string }[]
          >(`/api/v1/projects/${p.id}/members`);
          const found = list.find((item) => item.userId === member.userId);
          if (!found) return null;
          const normalizedRole: "OWNER" | "MEMBER" | "VIEWER" =
            found.role?.toUpperCase() === "OWNER" ? "OWNER"
              : found.role?.toUpperCase() === "VIEWER" ? "VIEWER" : "MEMBER";
          return [p.id, normalizedRole] as const;
        }),
      );
      const next: Record<string, "OWNER" | "MEMBER" | "VIEWER"> = {};
      for (const entry of results) {
        if (entry) next[entry[0]] = entry[1];
      }
      setAssignments(next);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setLoadingInit(false);
    }
  };

  useEffect(() => {
    loadAssignments();
  }, [member.userId]);

  const assignedIds = Object.keys(assignments);
  const unassignedProjects = projects.filter(
    (p) => !assignedIds.includes(p.id),
  );
  const assignedProjects = projects.filter((p) => assignedIds.includes(p.id));

  const handleAssign = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedProjectId) return;
    setBusy(true);
    setError("");
    try {
      await projectMemberRequest(
        `/api/v1/projects/${selectedProjectId}/members`,
        {
          method: "POST",
          body: JSON.stringify({
            userId: member.userId,
            email: member.email,
            role: assignRole,
          }),
        },
      );
      const proj = projects.find((p) => p.id === selectedProjectId);
      setAssignments((prev) => ({ ...prev, [selectedProjectId]: assignRole }));
      setSelectedProjectId("");
      toast(
        `Đã phân công ${member.fullName} (${assignRole === "OWNER" ? "Owner" : assignRole === "VIEWER" ? "Viewer" : "Member"}) vào ${proj?.name || "Project"}.`,
      );
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const handleChangeProjectRole = async (
    projectId: string,
    nextRole: "OWNER" | "MEMBER" | "VIEWER",
  ) => {
    setBusy(true);
    setError("");
    try {
      await projectMemberRequest(
        `/api/v1/projects/${projectId}/members/${member.userId}/role`,
        {
          method: "PATCH",
          body: JSON.stringify({ role: nextRole }),
        },
      );
      const proj = projects.find((p) => p.id === projectId);
      setAssignments((prev) => ({ ...prev, [projectId]: nextRole }));
      toast(
        `Đã chuyển ${member.fullName} sang quyền ${nextRole === "VIEWER" ? "Viewer (chỉ xem)" : "Member"} trong ${proj?.name || "Project"}.`,
      );
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const handleUnassign = async (projectId: string) => {
    setBusy(true);
    setError("");
    try {
      await projectMemberRequest(
        `/api/v1/projects/${projectId}/members/${member.userId}`,
        { method: "DELETE" },
      );
      const proj = projects.find((p) => p.id === projectId);
      setAssignments((prev) => {
        const copy = { ...prev };
        delete copy[projectId];
        return copy;
      });
      toast(`Đã hủy phân công khỏi ${proj?.name || "Project"}.`);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Modal
      title={`Phân công Project · ${member.fullName}`}
      onClose={onClose}
    >
      <div className="form-stack">
        <p className="dialog-intro">
          Chọn Project và vai trò (<strong>Member</strong> hoặc{" "}
          <strong>Viewer</strong>) cho <strong>{member.email}</strong>, hoặc
          bấm <strong>Hủy</strong> khi thành viên hoàn thành công việc.
        </p>

        {error && <Notice tone="error">{error}</Notice>}

        <form onSubmit={handleAssign} className="form-stack">
          <Field label="Thêm vào Project">
            <div style={{ display: "flex", gap: "8px", flexWrap: "wrap" }}>
              <Select
                aria-label="Chọn Project"
                value={selectedProjectId}
                disabled={busy || loadingInit || unassignedProjects.length === 0}
                style={{ flex: "1 1 180px" }}
                onChange={(e) => setSelectedProjectId(e.target.value)}
              >
                <option value="">
                  {unassignedProjects.length === 0
                    ? "Đã được phân công vào tất cả Project"
                    : "-- Chọn Project --"}
                </option>
                {unassignedProjects.map((p) => (
                  <option key={p.id} value={p.id}>
                    {p.name}
                  </option>
                ))}
              </Select>
              <Select
                aria-label="Chọn vai trò trong Project"
                value={assignRole}
                disabled={busy || loadingInit || unassignedProjects.length === 0}
                style={{ width: "auto", minWidth: 112 }}
                onChange={(e) =>
                  setAssignRole(e.target.value as "OWNER" | "MEMBER" | "VIEWER")
                }
              >
                <option value="MEMBER">Member</option>
                <option value="VIEWER">Viewer</option>
                <option value="OWNER">Owner</option>
              </Select>
              <Button
                type="submit"
                variant="primary"
                disabled={!selectedProjectId || busy || loadingInit}
              >
                Phân công
              </Button>
            </div>
          </Field>
        </form>

        <Field label={`Đang tham gia (${assignedProjects.length} Project)`}>
          {loadingInit ? (
            <p className="muted small-text">Đang tải danh sách phân công…</p>
          ) : assignedProjects.length === 0 ? (
            <Notice>
              Thành viên này chưa được phân công vào Project nào nên chưa thấy phòng làm việc.
            </Notice>
          ) : (
            <div className="task-list">
              {assignedProjects.map((p) => (
                <div className="task-row" key={p.id}>
                  <div>
                    <strong>{p.name}</strong>
                    {p.description && <small>{p.description}</small>}
                  </div>
                  <Select
                    aria-label={`Vai trò trong ${p.name}`}
                    value={assignments[p.id] || "MEMBER"}
                    disabled={busy}
                    style={{ width: "auto", minWidth: 112 }}
                    onChange={(e) =>
                      handleChangeProjectRole(
                        p.id,
                        e.target.value as "MEMBER" | "VIEWER",
                      )
                    }
                  >
                    <option value="MEMBER">Member</option>
                    <option value="VIEWER">Viewer</option>
                  </Select>
                  <Button
                    disabled={busy}
                    onClick={() => handleUnassign(p.id)}
                  >
                    Hủy
                  </Button>
                </div>
              ))}
            </div>
          )}
        </Field>

        <Field label="Room-specific access">
          {projects.some((project) => project.rooms?.length) ? (
            <div className="task-list">
              {projects.flatMap((project) =>
                (project.rooms || []).map((room) => (
                  <RoomMemberAssignment key={room.id} room={room} member={member} />
                )),
              )}
            </div>
          ) : (
            <Notice>This workspace has no rooms yet.</Notice>
          )}
        </Field>

        <div className="modal-actions">
          <Button onClick={onClose}>Đóng</Button>
        </div>
      </div>
    </Modal>
  );
}

function RoomMemberAssignment({
  room,
  member,
}: {
  room: { id: string; name: string };
  member: Member;
}) {
  const [role, setRole] = useState<"OWNER" | "MEMBER" | "VIEWER" | null>(null);
  const [source, setSource] = useState("");
  const [newRole, setNewRole] = useState<"OWNER" | "MEMBER" | "VIEWER">("MEMBER");
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const [error, setError] = useState("");
  const toast = useToast();

  const load = async () => {
    setLoading(true);
    try {
      const current = await projectMemberService.roomMembers(room.id);
      const found = current.find((item) => item.userId === member.userId);
      setRole(found ? found.role as "OWNER" | "MEMBER" | "VIEWER" : null);
      setSource(found ? String((found as Member & { source?: string }).source || "") : "");
      setError("");
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void load();
  }, [room.id, member.userId]);

  const save = async (nextRole: "OWNER" | "MEMBER" | "VIEWER") => {
    setBusy(true);
    setError("");
    try {
      if (role) await projectMemberService.changeRoomMemberRole(room.id, member.userId, nextRole);
      else await projectMemberService.addRoomMember(room.id, member.userId, nextRole);
      setRole(nextRole);
      setSource("ROOM");
      toast(`Room access updated for ${member.fullName}.`);
    } catch (err) {
      setError(errorMessage(err));
      toast(errorMessage(err), true);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="task-row" key={room.id}>
      <div>
        <strong>{room.name}</strong>
        <small>{loading ? "Loading room access…" : error || (role ? `${role}${source ? ` · ${source.toLowerCase()} access` : ""}` : "No room access")}</small>
      </div>
      {role && member.role !== "OWNER" ? (
        <Select
          aria-label={`Room role for ${member.fullName} in ${room.name}`}
          value={role === "OWNER" ? "OWNER" : role}
          disabled={loading || busy}
          style={{ width: "auto", minWidth: 112 }}
          onChange={(e) => void save(e.target.value as "OWNER" | "MEMBER" | "VIEWER")}
        >
          <option value="OWNER">Owner</option>
          <option value="MEMBER">Member</option>
          <option value="VIEWER">Viewer</option>
        </Select>
      ) : (
        !role && (
          <Select
            aria-label={`Role to grant ${member.fullName} in ${room.name}`}
            value={newRole}
            disabled={loading || busy || member.role === "OWNER"}
            style={{ width: "auto", minWidth: 112 }}
            onChange={(e) => setNewRole(e.target.value as "OWNER" | "MEMBER" | "VIEWER")}
          >
            <option value="OWNER">Owner</option>
            <option value="MEMBER">Member</option>
            <option value="VIEWER">Viewer</option>
          </Select>
        )
      )}
      {role && member.role !== "OWNER" ? (
        <Button disabled={loading || busy} onClick={() => setConfirming(true)}>
          Remove
        </Button>
      ) : (
        !role && (
          <Button
            disabled={loading || busy || member.role === "OWNER"}
            onClick={() => void save(newRole)}
          >
            Add
          </Button>
        )
      )}
      {confirming && (
        <Confirm
          title={`Remove ${member.fullName} from ${room.name}?`}
          description="This removes access to this room only; their workspace and project memberships will remain unchanged."
          confirmLabel="Remove from room"
          onClose={() => setConfirming(false)}
          onConfirm={async () => {
            setBusy(true);
            try {
              await projectMemberService.removeRoomMember(room.id, member.userId);
              setRole(null);
              setSource("");
              setConfirming(false);
              toast(`${member.fullName} was removed from ${room.name}.`);
            } catch (err) {
              setError(errorMessage(err));
              toast(errorMessage(err), true);
            } finally {
              setBusy(false);
            }
          }}
        />
      )}
    </div>
  );
}

// Modal tái sử dụng nếu muốn gắn nút "Phân công" trực tiếp trong trang chi tiết từng Project
export function ProjectMembersModal({
  projectId,
  projectName,
  onClose,
}: {
  projectId: string;
  projectName: string;
  onClose: () => void;
}) {
  const { members, can } = useWorkspace();
  const toast = useToast();
  const [assigned, setAssigned] = useState<
    {
      userId: string;
      fullName: string;
      email: string;
      avatarUrl?: string | null;
      role?: string;
    }[]
  >([]);
  const [selectedUserId, setSelectedUserId] = useState("");
  const [selectedRole, setSelectedRole] = useState<"MEMBER" | "VIEWER">(
    "MEMBER",
  );
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const loadAssigned = async () => {
    try {
      const list = await projectMemberRequest<
        {
          userId: string;
          fullName: string;
          email: string;
          avatarUrl?: string | null;
          role?: string;
        }[]
      >(`/api/v1/projects/${projectId}/members`);
      setAssigned(list);
    } catch (err) {
      setError(errorMessage(err));
    }
  };

  useEffect(() => {
    loadAssigned();
  }, [projectId]);

  const available = members.filter(
    (m) =>
      m.role !== "OWNER" && !assigned.some((a) => a.userId === m.userId),
  );

  return (
    <Modal title={`Thành viên Project · ${projectName}`} onClose={onClose}>
      <div className="form-stack">
        {error && <Notice tone="error">{error}</Notice>}

        {can.manageMembers && (
          <Field label="Phân công thành viên từ Workspace">
            <div style={{ display: "flex", gap: "8px", flexWrap: "wrap" }}>
              <Select
                aria-label="Chọn thành viên"
                value={selectedUserId}
                disabled={busy || available.length === 0}
                style={{ flex: "1 1 180px" }}
                onChange={(e) => setSelectedUserId(e.target.value)}
              >
                <option value="">-- Chọn thành viên --</option>
                {available.map((m) => (
                  <option key={m.userId} value={m.userId}>
                    {m.fullName} ({m.email})
                  </option>
                ))}
              </Select>
              <Select
                aria-label="Chọn vai trò"
                value={selectedRole}
                disabled={busy || available.length === 0}
                style={{ width: "auto", minWidth: 112 }}
                onChange={(e) =>
                  setSelectedRole(e.target.value as "MEMBER" | "VIEWER")
                }
              >
                <option value="MEMBER">Member</option>
                <option value="VIEWER">Viewer</option>
              </Select>
              <Button
                variant="primary"
                disabled={!selectedUserId || busy}
                onClick={async () => {
                  setBusy(true);
                  setError("");
                  try {
                    await projectMemberRequest(
                      `/api/v1/projects/${projectId}/members`,
                      {
                        method: "POST",
                        body: JSON.stringify({
                          userId: selectedUserId,
                          role: selectedRole,
                        }),
                      },
                    );
                    setSelectedUserId("");
                    await loadAssigned();
                    toast("Đã phân công thành viên vào Project.");
                  } catch (err) {
                    setError(errorMessage(err));
                  } finally {
                    setBusy(false);
                  }
                }}
              >
                Phân công
              </Button>
            </div>
          </Field>
        )}

        <Field label={`Đang hoạt động (${assigned.length})`}>
          {assigned.length === 0 ? (
            <Notice>Chưa có thành viên nào được phân công vào Project này.</Notice>
          ) : (
            <div className="task-list">
              {assigned.map((a, i) => (
                <div className="task-row" key={a.userId}>
                  <div className="member-name">
                    <Avatar
                      name={a.fullName}
                      src={a.avatarUrl || undefined}
                      tone={i}
                    />
                    <span>
                      <strong>{a.fullName}</strong>
                      <small>{a.email}</small>
                    </span>
                  </div>
                  {can.manageMembers ? (
                    <Select
                      aria-label={`Vai trò của ${a.fullName}`}
                      value={a.role === "OWNER" ? "OWNER" : a.role === "VIEWER" ? "VIEWER" : "MEMBER"}
                      disabled={busy}
                      style={{ width: "auto", minWidth: 112 }}
                      onChange={async (e) => {
                        const nextRole = e.target.value as "OWNER" | "MEMBER" | "VIEWER";
                        setBusy(true);
                        setError("");
                        try {
                          await projectMemberRequest(
                            `/api/v1/projects/${projectId}/members/${a.userId}/role`,
                            {
                              method: "PATCH",
                              body: JSON.stringify({ role: nextRole }),
                            },
                          );
                          await loadAssigned();
                          toast(`Đã cập nhật vai trò của ${a.fullName}.`);
                        } catch (err) {
                          setError(errorMessage(err));
                        } finally {
                          setBusy(false);
                        }
                      }}
                    >
                      <option value="MEMBER">Member</option>
                      <option value="VIEWER">Viewer</option>
                      <option value="OWNER">Owner</option>
                    </Select>
                  ) : (
                    <RoleBadge
                      role={
                        a.role?.toUpperCase() === "VIEWER" ? "VIEWER" : "MEMBER"
                      }
                    />
                  )}
                  {can.manageMembers && (
                    <Button
                      disabled={busy}
                      onClick={async () => {
                        setBusy(true);
                        setError("");
                        try {
                          await projectMemberRequest(
                            `/api/v1/projects/${projectId}/members/${a.userId}`,
                            { method: "DELETE" },
                          );
                          await loadAssigned();
                          toast(`Đã hủy phân công ${a.fullName}.`);
                        } catch (err) {
                          setError(errorMessage(err));
                        } finally {
                          setBusy(false);
                        }
                      }}
                    >
                      Hủy
                    </Button>
                  )}
                </div>
              ))}
            </div>
          )}
        </Field>

        <div className="modal-actions">
          <Button onClick={onClose}>Đóng</Button>
        </div>
      </div>
    </Modal>
  );
}

export function Tasks() {
  const { tasks, setTasks, demo, workspace, members, can, setNotifications } = useWorkspace();
  const { user } = useAuth();
  const toast = useToast();
  const [filter, setFilter] = useState("all");
  const [adding, setAdding] = useState(false);
  const [title, setTitle] = useState("");
  const [description, setDescription] = useState("");
  const [project, setProject] = useState(workspace?.projects[0]?.name || "");
  const [assigneeId, setAssigneeId] = useState("");
  const [priority, setPriority] = useState<"NORMAL" | "IMPORTANT">("NORMAL");
  const [due, setDue] = useState("");
  const [busy, setBusy] = useState(false);
  const [reportingTask, setReportingTask] = useState<Task | null>(null);
  const [completionNote, setCompletionNote] = useState("");

  const items = tasks.filter(
    (t) =>
      filter === "all" ||
      (filter === "open"
        ? !t.done
        : filter === "important"
          ? t.priority === "IMPORTANT"
          : t.done),
  );

  const handleToggleDone = async (t: Task) => {
    if (!t.done) {
      setCompletionNote("");
      setReportingTask(t);
      return;
    }
    if (demo) {
      setTasks((prev) =>
        prev.map((task) =>
          task.id === t.id ? { ...task, done: false, status: "OPEN" } : task,
        ),
      );
      return;
    }
    try {
      const updated = await taskService.reopen(t.id);
      setTasks((prev) =>
        prev.map((task) => (task.id === t.id ? updated : task)),
      );
      toast("Đã mở lại công việc.");
    } catch (err) {
      toast(errorMessage(err), true);
    }
  };

  const handleConfirmComplete = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!reportingTask) return;
    setBusy(true);
    try {
      if (demo) {
        const actorName = "Alex Morgan";
        setTasks((prev) =>
          prev.map((task) =>
            task.id === reportingTask.id
              ? {
                  ...task,
                  done: true,
                  status: "COMPLETED",
                  completionNote: completionNote.trim() || undefined,
                }
              : task,
          ),
        );
        setNotifications((prev) => [
          {
            id: crypto.randomUUID(),
            workspaceId: workspace?.id,
            senderName: actorName,
            type: "TASK_COMPLETED",
            priority: "IMPORTANT",
            title: `Báo cáo hoàn thành task: ${reportingTask.title}`,
            detail: `${actorName} đã báo cáo hoàn thành task "${reportingTask.title}"${completionNote.trim() ? `. Ghi chú: ${completionNote.trim()}` : "."}`,
            path: "/tasks",
            read: false,
            time: "Vừa xong",
          },
          ...prev,
        ]);
      } else {
        const updated = await taskService.complete(
          reportingTask.id,
          completionNote.trim(),
        );
        setTasks((prev) =>
          prev.map((task) => (task.id === reportingTask.id ? updated : task)),
        );
      }
      toast("Đã báo cáo hoàn thành công việc cho Owner.");
      setReportingTask(null);
      setCompletionNote("");
    } catch (err) {
      toast(errorMessage(err), true);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="page">
      <div className="page-heading">
        <div>
          <div className="eyebrow">A LITTLE FOCUS GOES A LONG WAY</div>
          <Heading level={1}>
            My tasks<span className="blue-text">.</span>
          </Heading>
          <p>
            {can.manageMembers
              ? "Giao việc cho thành viên và theo dõi báo cáo hoàn thành theo thời gian thực."
              : "Xem công việc được giao và báo cáo tiến độ hoàn thành cho Owner."}
          </p>
        </div>
        <Button variant="primary" icon="plus" onClick={() => setAdding(true)}>
          {can.manageMembers ? "Giao task mới" : demo ? "Add demo task" : "Tạo task"}
        </Button>
      </div>
      {demo && (
        <Notice>
          Sample task list. Changes are local to this demo session.
        </Notice>
      )}
      <div className="tabs">
        {[
          { key: "all", label: "All" },
          { key: "open", label: "Open" },
          { key: "important", label: "Quan trọng" },
          { key: "completed", label: "Completed" },
        ].map((f) => (
          <Button
            key={f.key}
            variant="ghost"
            className={f.key === filter ? "active" : ""}
            onClick={() => setFilter(f.key)}
          >
            {f.label}
            <span className="tab-count">
              {
                tasks.filter(
                  (t) =>
                    f.key === "all" ||
                    (f.key === "open"
                      ? !t.done
                      : f.key === "important"
                        ? t.priority === "IMPORTANT"
                        : t.done),
                ).length
              }
            </span>
          </Button>
        ))}
      </div>
      <div className="task-list">
        {items.map((t) => (
          <div className={`task-row ${t.done ? "done" : ""}`} key={t.id}>
            <Input
              type="checkbox"
              aria-label={`Complete ${t.title}`}
              checked={t.done}
              onChange={() => void handleToggleDone(t)}
            />
            <div>
              <strong style={{ display: "inline-flex", alignItems: "center", gap: 6, flexWrap: "wrap" }}>
                {t.title}
                {t.priority === "IMPORTANT" && (
                  <span
                    style={{
                      fontSize: 11,
                      fontWeight: 600,
                      padding: "1px 7px",
                      borderRadius: 999,
                      background: "rgba(220, 38, 38, 0.12)",
                      color: "#dc2626",
                    }}
                  >
                    Quan trọng
                  </span>
                )}
              </strong>
              <small>
                {t.project || "Personal task"}
                {t.assigneeName ? ` · Giao cho: ${t.assigneeName}` : ""}
                {t.createdByName ? ` · Người giao: ${t.createdByName}` : ""}
              </small>
              {t.description && (
                <small style={{ display: "block", marginTop: 2 }}>
                  {t.description}
                </small>
              )}
              {t.done && t.completionNote && (
                <small style={{ display: "block", marginTop: 2, color: "#15803d" }}>
                  Báo cáo hoàn thành: {t.completionNote}
                </small>
              )}
            </div>
            <span
              className={
                t.due === "Today"
                  ? "warning-text small-text"
                  : "muted small-text"
              }
            >
              {t.due}
            </span>
            <div style={{ display: "inline-flex", alignItems: "center", gap: 4 }}>
              {!t.done && (
                <Button
                  variant="ghost"
                  onClick={() => {
                    setCompletionNote("");
                    setReportingTask(t);
                  }}
                >
                  Báo cáo xong
                </Button>
              )}
              {(demo ||
                can.manageMembers ||
                t.createdById === (user?.id || user?.userId)) && (
                <IconButton
                  icon="trash"
                  label={`Delete ${t.title}`}
                  onClick={async () => {
                    if (demo) {
                      setTasks((prev) => prev.filter((task) => task.id !== t.id));
                      return;
                    }
                    try {
                      await taskService.remove(t.id);
                      setTasks((prev) => prev.filter((task) => task.id !== t.id));
                      toast("Đã xóa công việc.");
                    } catch (err) {
                      toast(errorMessage(err), true);
                    }
                  }}
                />
              )}
            </div>
          </div>
        ))}
      </div>
      {!items.length && (
        <EmptyState
          icon="check"
          title="A clear head. A clean slate."
          description="Add a task or switch the filter to see completed work."
        />
      )}
      {adding && (
        <Modal
          title={can.manageMembers ? "Giao công việc mới" : "Tạo công việc mới"}
          onClose={() => setAdding(false)}
        >
          <form
            className="form-stack"
            onSubmit={async (e) => {
              e.preventDefault();
              if (!title.trim()) return;
              setBusy(true);
              try {
                const selectedProject = workspace?.projects.find(
                  (p) => p.name === project,
                );
                const selectedMember = members.find(
                  (m) => m.userId === assigneeId,
                );
                if (demo) {
                  setTasks((prev) => [
                    {
                      id: crypto.randomUUID(),
                      workspaceId: workspace?.id,
                      projectId: selectedProject?.id,
                      title: title.trim(),
                      description: description.trim() || undefined,
                      project,
                      assigneeId: assigneeId || undefined,
                      assigneeName: selectedMember?.fullName,
                      createdByName: "Alex Morgan",
                      priority,
                      due: due || "No due date",
                      done: false,
                      status: "OPEN",
                    },
                    ...prev,
                  ]);
                } else if (workspace?.id) {
                  const created = await taskService.create(workspace.id, {
                    title: title.trim(),
                    description: description.trim() || undefined,
                    projectId: selectedProject?.id,
                    project,
                    assigneeId: assigneeId || undefined,
                    due: due || "No due date",
                    priority,
                  });
                  setTasks((prev) => [created, ...prev]);
                }
                toast(
                  assigneeId
                    ? "Đã giao task và gửi thông báo cho thành viên."
                    : "Đã tạo công việc mới.",
                );
                setTitle("");
                setDescription("");
                setAssigneeId("");
                setPriority("NORMAL");
                setDue("");
                setAdding(false);
              } catch (err) {
                toast(errorMessage(err), true);
              } finally {
                setBusy(false);
              }
            }}
          >
            <Field label="Tiêu đề công việc">
              <Input
                required
                placeholder="Ví dụ: Hoàn thiện giao diện chat"
                value={title}
                onChange={(e) => setTitle(e.target.value)}
              />
            </Field>
            <Field label="Mô tả chi tiết (không bắt buộc)">
              <Textarea
                rows={3}
                placeholder="Yêu cầu cụ thể, tài liệu liên quan…"
                value={description}
                onChange={(e) => setDescription(e.target.value)}
              />
            </Field>
            <Field label="Project">
              <Select
                value={project}
                onChange={(e) => setProject(e.target.value)}
              >
                <option value="">Personal</option>
                {workspace?.projects.map((p) => (
                  <option key={p.id} value={p.name}>
                    {p.name}
                  </option>
                ))}
              </Select>
            </Field>
            {can.manageMembers && (
              <Field label="Giao cho thành viên (tự động gửi thông báo)">
                <Select
                  value={assigneeId}
                  onChange={(e) => setAssigneeId(e.target.value)}
                >
                  <option value="">-- Không chỉ định (Tự làm) --</option>
                  {members.map((m) => (
                    <option key={m.userId} value={m.userId}>
                      {m.fullName} ({m.email})
                    </option>
                  ))}
                </Select>
              </Field>
            )}
            <Field label="Mức độ ưu tiên">
              <Select
                value={priority}
                onChange={(e) =>
                  setPriority(e.target.value as "NORMAL" | "IMPORTANT")
                }
              >
                <option value="NORMAL">Bình thường</option>
                <option value="IMPORTANT">Quan trọng</option>
              </Select>
            </Field>
            <Field label="Due date">
              <Input
                type="date"
                value={due}
                onChange={(e) => setDue(e.target.value)}
              />
            </Field>
            <div className="modal-actions">
              <Button onClick={() => setAdding(false)}>Hủy</Button>
              <Button type="submit" variant="primary" loading={busy}>
                {can.manageMembers && assigneeId ? "Giao task" : "Add task"}
              </Button>
            </div>
          </form>
        </Modal>
      )}
      {reportingTask && (
        <Modal
          title="Báo cáo hoàn thành công việc"
          onClose={() => setReportingTask(null)}
        >
          <form className="form-stack" onSubmit={handleConfirmComplete}>
            <p className="dialog-intro">
              Xác nhận đã hoàn thành <strong>{reportingTask.title}</strong>. Hệ
              thống sẽ gửi thông báo quan trọng báo cáo cho Owner.
            </p>
            <Field label="Ghi chú báo cáo (không bắt buộc)">
              <Textarea
                rows={3}
                placeholder="Tóm tắt kết quả hoặc link kiểm tra…"
                value={completionNote}
                onChange={(e) => setCompletionNote(e.target.value)}
              />
            </Field>
            <div className="modal-actions">
              <Button onClick={() => setReportingTask(null)}>Hủy</Button>
              <Button type="submit" variant="primary" loading={busy}>
                Gửi báo cáo hoàn thành
              </Button>
            </div>
          </form>
        </Modal>
      )}
    </div>
  );
}

export function Notifications() {
  const { notifications, setNotifications, demo, base, workspace, members, can } =
    useWorkspace();
  const toast = useToast();
  const [filter, setFilter] = useState("all");
  const [composing, setComposing] = useState(false);
  const [title, setTitle] = useState("");
  const [detail, setDetail] = useState("");
  const [target, setTarget] = useState<"ALL" | "USER">("ALL");
  const [priority, setPriority] = useState<"NORMAL" | "IMPORTANT">("IMPORTANT");
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);

  const items = notifications.filter((n) => {
    if (filter === "unread") return !n.read;
    if (filter === "important") return n.priority === "IMPORTANT";
    if (filter === "tasks")
      return n.type === "TASK_ASSIGNED" || n.type === "TASK_COMPLETED";
    return true;
  });

  const toggleRecipient = (userId: string) => {
    setSelectedIds((prev) =>
      prev.includes(userId)
        ? prev.filter((id) => id !== userId)
        : [...prev, userId],
    );
  };

  const handleSendAnnouncement = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!title.trim() || !detail.trim()) return;
    if (target === "USER" && selectedIds.length === 0) {
      toast("Vui lòng chọn ít nhất một thành viên nhận thông báo.", true);
      return;
    }
    setBusy(true);
    try {
      if (demo) {
        const recipientsLabel =
          target === "ALL"
            ? "toàn bộ thành viên"
            : members
                .filter((m) => selectedIds.includes(m.userId))
                .map((m) => m.fullName)
                .join(", ");
        setNotifications((prev) => [
          {
            id: crypto.randomUUID(),
            workspaceId: workspace?.id,
            senderName: "Alex Morgan",
            type: target === "ALL" ? "ANNOUNCEMENT" : "DIRECT_MESSAGE",
            priority,
            title: title.trim(),
            detail: `${detail.trim()} (Gửi tới: ${recipientsLabel})`,
            path: "/notifications",
            read: false,
            time: "Vừa xong",
          },
          ...prev,
        ]);
      } else if (workspace?.id) {
        const created = await notificationService.sendAnnouncement(
          workspace.id,
          {
            title: title.trim(),
            detail: detail.trim(),
            target,
            priority,
            recipientIds: target === "USER" ? selectedIds : undefined,
          },
        );
        if (created.length) {
          setNotifications((prev) => {
            const mine = created.filter(
              (c) => !prev.some((existing) => existing.id === c.id),
            );
            return [...mine.slice(0, 1), ...prev];
          });
        }
      }
      toast("Đã gửi thông báo.");
      setTitle("");
      setDetail("");
      setTarget("ALL");
      setPriority("IMPORTANT");
      setSelectedIds([]);
      setComposing(false);
    } catch (err) {
      toast(errorMessage(err), true);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="page">
      <div className="page-heading">
        <div>
          <div className="eyebrow">STAY IN THE LOOP</div>
          <Heading level={1}>
            Notifications<span className="blue-text">.</span>
          </Heading>
          <p>
            Thông báo quan trọng từ Owner, phân công task và báo cáo hoàn thành
            công việc.
          </p>
        </div>
        <div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}>
          {can.manageMembers && (
            <Button
              variant="primary"
              icon="send"
              onClick={() => setComposing(true)}
            >
              Gửi thông báo
            </Button>
          )}
          <Button
            icon="check"
            disabled={!notifications.some((n) => !n.read)}
            onClick={async () => {
              setNotifications((prev) =>
                prev.map((n) => ({ ...n, read: true })),
              );
              if (!demo && workspace?.id) {
                try {
                  await notificationService.markAllRead(workspace.id);
                } catch (err) {
                  toast(errorMessage(err), true);
                }
              }
            }}
          >
            Mark all as read
          </Button>
        </div>
      </div>
      <div className="tabs">
        {[
          { key: "all", label: "All" },
          { key: "unread", label: "Unread" },
          { key: "important", label: "Quan trọng" },
          { key: "tasks", label: "Công việc" },
        ].map((f) => (
          <Button
            key={f.key}
            variant="ghost"
            className={filter === f.key ? "active" : ""}
            onClick={() => setFilter(f.key)}
          >
            {f.label}
          </Button>
        ))}
      </div>
      <div className="notification-list">
        {items.map((n) => (
          <div
            className={`notification-row ${n.read ? "" : "unread"}`}
            key={n.id}
            style={
              n.priority === "IMPORTANT"
                ? { borderLeft: "3px solid #dc2626" }
                : undefined
            }
          >
            <span className="notification-icon">
              <Icon
                name={
                  n.type === "TASK_ASSIGNED" || n.type === "TASK_COMPLETED"
                    ? "tasks"
                    : n.type === "mention"
                      ? "chat"
                      : n.type === "document"
                        ? "file"
                        : n.priority === "IMPORTANT"
                          ? "alert"
                          : "bell"
                }
              />
            </span>
            <Link
              to={`${base}${n.path}`}
              onClick={() => {
                setNotifications((prev) =>
                  prev.map((item) =>
                    item.id === n.id ? { ...item, read: true } : item,
                  ),
                );
                if (!demo && !n.read) {
                  void notificationService.markRead(n.id, true).catch(() => {});
                }
              }}
            >
              <strong style={{ display: "inline-flex", alignItems: "center", gap: 6, flexWrap: "wrap" }}>
                {n.title}
                {n.priority === "IMPORTANT" && (
                  <span
                    style={{
                      fontSize: 11,
                      fontWeight: 600,
                      padding: "1px 7px",
                      borderRadius: 999,
                      background: "rgba(220, 38, 38, 0.12)",
                      color: "#dc2626",
                    }}
                  >
                    Quan trọng
                  </span>
                )}
              </strong>
              <p>{n.detail}</p>
              <small>
                {n.senderName ? `Từ: ${n.senderName} · ` : ""}
                {n.time}
                {demo ? " · Sample notification" : ""}
              </small>
            </Link>
            <div style={{ display: "inline-flex", alignItems: "center", gap: 2 }}>
              <IconButton
                icon={n.read ? "refresh" : "check"}
                label={n.read ? "Mark unread" : "Mark as read"}
                onClick={() => {
                  const nextRead = !n.read;
                  setNotifications((prev) =>
                    prev.map((item) =>
                      item.id === n.id ? { ...item, read: nextRead } : item,
                    ),
                  );
                  if (!demo) {
                    void notificationService.markRead(n.id, nextRead).catch(() => {});
                  }
                }}
              />
              <IconButton
                icon="trash"
                label="Delete notification"
                onClick={async () => {
                  setNotifications((prev) =>
                    prev.filter((item) => item.id !== n.id),
                  );
                  if (!demo) {
                    try {
                      await notificationService.remove(n.id);
                    } catch (err) {
                      toast(errorMessage(err), true);
                    }
                  }
                }}
              />
            </div>
            {!n.read && <span className="unread-dot" />}
          </div>
        ))}
      </div>
      {!items.length && (
        <EmptyState
          icon="bell"
          title="You’re all caught up"
          description="Chưa có thông báo nào trong mục này."
        />
      )}
      {composing && can.manageMembers && (
        <Modal
          title="Gửi thông báo quan trọng"
          onClose={() => setComposing(false)}
        >
          <form className="form-stack" onSubmit={handleSendAnnouncement}>
            <Field label="Đối tượng nhận">
              <Select
                value={target}
                onChange={(e) => setTarget(e.target.value as "ALL" | "USER")}
              >
                <option value="ALL">Toàn bộ thành viên trong Workspace</option>
                <option value="USER">Chọn từng người cụ thể</option>
              </Select>
            </Field>
            {target === "USER" && (
              <Field label={`Chọn người nhận (${selectedIds.length})`}>
                <div className="task-list">
                  {members.map((m) => (
                    <label
                      className="task-row"
                      key={m.userId}
                      style={{ cursor: "pointer" }}
                    >
                      <Input
                        type="checkbox"
                        checked={selectedIds.includes(m.userId)}
                        onChange={() => toggleRecipient(m.userId)}
                      />
                      <div>
                        <strong>{m.fullName}</strong>
                        <small>{m.email}</small>
                      </div>
                      <RoleBadge role={m.role} />
                    </label>
                  ))}
                </div>
              </Field>
            )}
            <Field label="Mức độ">
              <Select
                value={priority}
                onChange={(e) =>
                  setPriority(e.target.value as "NORMAL" | "IMPORTANT")
                }
              >
                <option value="IMPORTANT">Quan trọng</option>
                <option value="NORMAL">Bình thường</option>
              </Select>
            </Field>
            <Field label="Tiêu đề">
              <Input
                required
                placeholder="Ví dụ: Deadline nộp bản thiết kế tuần này"
                value={title}
                onChange={(e) => setTitle(e.target.value)}
              />
            </Field>
            <Field label="Nội dung thông báo">
              <Textarea
                required
                rows={4}
                placeholder="Nhập nội dung chi tiết cần thông báo…"
                value={detail}
                onChange={(e) => setDetail(e.target.value)}
              />
            </Field>
            <div className="modal-actions">
              <Button onClick={() => setComposing(false)}>Hủy</Button>
              <Button type="submit" variant="primary" loading={busy}>
                Gửi thông báo
              </Button>
            </div>
          </form>
        </Modal>
      )}
    </div>
  );
}

export function ActivityFeed() {
  const { activity, demo, base, members } = useWorkspace();
  const { user } = useAuth();
  const [query, setQuery] = useState("");
  return (
    <div className="page">
      <div className="page-heading">
        <div>
          <div className="eyebrow">PROGRESS, IN PERSPECTIVE</div>
          <Heading level={1}>
            Workspace activity<span className="blue-text">.</span>
          </Heading>
          <p>
            {demo
              ? "Sample team activity and changes from this session."
              : "Actions performed in this browser session. A server audit trail is not yet available."}
          </p>
        </div>
      </div>
      <div className="list-toolbar">
        <div className="search-input">
          <Icon name="search" />
          <Input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            aria-label="Search activity"
            placeholder="Find an update…"
          />
        </div>
      </div>
      <div className="activity-feed">
        {activity
          .filter((a) =>
            `${a.actor} ${a.target} ${a.action}`
              .toLowerCase()
              .includes(query.toLowerCase()),
          )
          .map((a, i) => (
            <Link key={a.id} to={`${base}${a.path}`}>
              <Avatar
                name={a.actor}
                src={resolveAvatarUrl(a.actor, members, user)}
                tone={i}
              />
              <div>
                <strong>{a.actor}</strong> {a.action} <b>{a.target}</b>
                <small>{a.time}</small>
              </div>
              <Icon name={a.icon} />
            </Link>
          ))}
      </div>
      {!activity.length && (
        <EmptyState
          icon="clock"
          title="Your story starts here"
          description="Create a project or a room to see your session activity."
        />
      )}
    </div>
  );
}