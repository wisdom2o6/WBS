import { useEffect, useRef, useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { useAuth } from "../context/AuthContext";
import { useWorkspace } from "../context/WorkspaceContext";
import {
  Avatar,
  Button,
  Confirm,
  Field,
  Heading,
  Input,
  Notice,
  Textarea,
  useToast,
} from "../components/ui";
import { Icon } from "../components/Icon";
import { PermissionNote, RoleBadge } from "../components/patterns";
import { errorMessage } from "../services/workspace";
import { profileService, type UserProfile } from "../services/profile";
import {
  readCanvasPrefs,
  writeCanvasPrefs,
} from "../features/canvas/types";

export default function Settings() {
  const { workspace } = useWorkspace();
  return <SettingsForm key={workspace?.id || "no-workspace"} />;
}

function SettingsForm() {
  const { user, logout, updateUser } = useAuth();
  const { workspace, update, remove, demo, base, can, role } = useWorkspace();
  const canManage = can.manageWorkspace;
  const [params, setParams] = useSearchParams();
  const tab = params.get("tab") || "Profile";
  const setTab = (t: string) => setParams(t === "Profile" ? {} : { tab: t });
  const [canvasPrefs, setCanvasPrefs] = useState(readCanvasPrefs);
  const [name, setName] = useState(workspace?.name || "");
  const [description, setDescription] = useState(workspace?.description || "");
  const [fullName, setFullName] = useState(
    user?.fullName || "",
  );
  const [profile, setProfile] = useState<UserProfile | null>(null);
  const [profileLoading, setProfileLoading] = useState(!demo);
  const [profileError, setProfileError] = useState("");
  const [profileBusy, setProfileBusy] = useState(false);
  const [avatarBusy, setAvatarBusy] = useState(false);
  const [avatarConfirm, setAvatarConfirm] = useState(false);
  const [currentPassword, setCurrentPassword] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [passwordBusy, setPasswordBusy] = useState(false);
  const avatarInput = useRef<HTMLInputElement>(null);
  const [theme, setTheme] = useState(
    localStorage.getItem("wbs:theme") || "light",
  );
  const [busy, setBusy] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const toast = useToast();
  const navigate = useNavigate();

  useEffect(() => {
    if (demo) return;
    let active = true;
    profileService.get()
      .then((data) => {
        if (!active) return;
        setProfile(data);
        setFullName(data.fullName || "");
        updateUser(data);
      })
      .catch((err) => {
        if (active) setProfileError(errorMessage(err));
      })
      .finally(() => {
        if (active) setProfileLoading(false);
      });
    return () => {
      active = false;
    };
  }, [demo, updateUser]);

  return (
    <div className="page settings-page">
      <div className="page-heading">
        <div>
          <div className="eyebrow">MAKE YOURSELF AT HOME</div>
          <Heading level={1}>
            Settings<span className="blue-text">.</span>
          </Heading>
          <p>A workspace that works the way you do.</p>
        </div>
      </div>
      <div className="settings-layout">
        <nav className="settings-nav">
          <span className="eyebrow settings-nav-label">ACCOUNT</span>
          {["Profile", "Preferences", "Security", "Workspace"].map((t) => (
            <Button
              key={t}
              variant="ghost"
              className={`${tab === t ? "active" : ""} ${t === "Workspace" ? "settings-nav-workspace" : ""}`}
              aria-current={tab === t ? "page" : undefined}
              icon={
                {
                  Profile: "users",
                  Workspace: "folder",
                  Security: "shield",
                  Preferences: "sun",
                }[t]
              }
              onClick={() => setTab(t)}
            >
              {t}
            </Button>
          ))}
        </nav>
        <div className="settings-content">
          {tab === "Profile" && (
            <>
              <Heading>Personal information</Heading>
              <p className="muted">The details that make this space yours.</p>
              <div className="account-avatar">
                <Avatar name={fullName || "You"} src={profile?.avatarUrl || user?.avatarUrl} />
                <div>
                  <strong>{fullName}</strong>
                  <small>{demo ? "Demo account" : user?.email}</small>
                </div>
              </div>
              {profileError && <Notice tone="error">{profileError}</Notice>}
              {profileLoading && <Notice>Loading your account profile…</Notice>}
              <form
                className="form-stack"
                onSubmit={async (e) => {
                  e.preventDefault();
                  if (demo || !fullName.trim()) return;
                  setProfileBusy(true);
                  setProfileError("");
                  try {
                    const updated = await profileService.update(fullName.trim());
                    setProfile(updated);
                    setFullName(updated.fullName || "");
                    updateUser(updated);
                    toast("Display name updated.");
                  } catch (err) {
                    setProfileError(errorMessage(err));
                    toast(errorMessage(err), true);
                  } finally {
                    setProfileBusy(false);
                  }
                }}
              >
                {demo && (
                  <Notice>
                    This sample profile is read-only. Sign in to change account details.
                  </Notice>
                )}
                <Field label="Full name">
                  <Input
                    disabled={demo || profileLoading || profileBusy}
                    required
                    maxLength={100}
                    value={fullName}
                    onChange={(e) => setFullName(e.target.value)}
                  />
                </Field>
                <Field label="Username">
                  <Input
                    readOnly
                    value={demo ? "—" : user?.username || ""}
                  />
                </Field>
                <Field label="Email">
                  <Input
                    readOnly
                    value={demo ? "—" : user?.email || ""}
                  />
                </Field>
                <input
                  ref={avatarInput}
                  type="file"
                  accept="image/png,image/jpeg"
                  hidden
                  onChange={async (e) => {
                    const file = e.target.files?.[0];
                    e.target.value = "";
                    if (!file || demo) return;
                    setAvatarBusy(true);
                    setProfileError("");
                    try {
                      const updated = await profileService.uploadAvatar(file);
                      setProfile(updated);
                      updateUser(updated);
                      toast("Avatar updated.");
                    } catch (err) {
                      setProfileError(errorMessage(err));
                      toast(errorMessage(err), true);
                    } finally {
                      setAvatarBusy(false);
                    }
                  }}
                />
                <div className="modal-actions">
                  <Button
                    type="button"
                    disabled={demo || profileLoading || avatarBusy}
                    loading={avatarBusy}
                    onClick={() => avatarInput.current?.click()}
                  >
                    {avatarBusy ? "Uploading avatar…" : "Change avatar"}
                  </Button>
                  {(profile?.avatarUrl || user?.avatarUrl) && (
                    <Button
                      type="button"
                      variant="ghost"
                      disabled={demo || avatarBusy}
                      onClick={() => setAvatarConfirm(true)}
                    >
                      Remove avatar
                    </Button>
                  )}
                  <Button type="submit" variant="primary" loading={profileBusy}
                    disabled={demo || profileLoading || !fullName.trim()}>
                    {profileBusy ? "Saving…" : "Save profile"}
                  </Button>
                </div>
              </form>
            </>
          )}
          {tab === "Workspace" && (
            <>
              <Heading>Workspace details</Heading>
              <p className="muted">
                A name and a little context for your shared space.
              </p>
              <div className="settings-role-row">
                <span className="workspace-avatar">
                  {workspace?.name.slice(0, 1) || "W"}
                </span>
                <div>
                  <strong>{workspace?.name || "No workspace"}</strong>
                  <small>Your role in this workspace</small>
                </div>
                <RoleBadge role={role} />
              </div>
              {!canManage && (
                <PermissionNote role={role}>
                  Only workspace owners can change workspace details or delete
                  the workspace.
                </PermissionNote>
              )}
              <form
                className="form-stack"
                onSubmit={async (e) => {
                  e.preventDefault();
                  if (!workspace) return;
                  setBusy(true);
                  try {
                    await update(
                      "workspace",
                      workspace.id,
                      name.trim(),
                      description,
                    );
                  } catch (err) {
                    toast(errorMessage(err), true);
                  } finally {
                    setBusy(false);
                  }
                }}
              >
                <Field label="Workspace name">
                  <Input
                    required
                    disabled={!canManage}
                    maxLength={100}
                    value={name}
                    onChange={(e) => setName(e.target.value)}
                  />
                </Field>
                <Field label="Description">
                  <Textarea
                    disabled={!canManage}
                    value={description}
                    onChange={(e) => setDescription(e.target.value)}
                    rows={3}
                  />
                </Field>
                <div className="settings-permissions">
                  <Icon name="users" />
                  <div>
                    <strong>Members & permissions</strong>
                    <p className="muted small-text">
                      Manage access in one place.
                    </p>
                  </div>
                  <Link className="text-link" to={`${base}/members`}>
                    Manage
                    <Icon name="arrow" size={14} />
                  </Link>
                </div>
                {canManage && (
                  <Button
                    variant="primary"
                    type="submit"
                    loading={busy}
                    disabled={!workspace}
                  >
                    {busy ? "Saving…" : "Save workspace"}
                  </Button>
                )}
              </form>
              {canManage && (
                <div className="danger-zone">
                  <Heading level={3}>Delete workspace</Heading>
                  <p>
                    Permanently remove this workspace, its projects, rooms, and
                    canvas data.
                  </p>
                  <Button
                    variant="danger"
                    disabled={!canManage || !workspace}
                    onClick={() => setDeleting(true)}
                  >
                    Delete workspace
                  </Button>
                </div>
              )}
            </>
          )}
          {tab === "Security" && (
            <>
              <Heading>Account & workspace security</Heading>
              <p className="muted">
                Manage your authentication method and active browser session.
              </p>
              <div className="security-item">
                <Icon name="shield" />
                <div>
                  <strong>Authentication</strong>
                  <p>
                    {demo
                      ? "Demo session · Not authenticated"
                      : profile?.authProvider === "GOOGLE"
                        ? "Google sign-in · No local password is set."
                        : profile?.authProvider === "LOCAL_GOOGLE"
                          ? "Password sign-in with Google sign-in enabled."
                          : "Password sign-in."}
                  </p>
                </div>
              </div>
              <div className="settings-section">
                <Heading level={3}>Change password</Heading>
                {profileLoading ? (
                  <Notice>Loading password settings…</Notice>
                ) : profile?.hasPassword ? (
                  <form
                    className="form-stack"
                    onSubmit={async (e) => {
                      e.preventDefault();
                      if (newPassword !== confirmPassword) {
                        toast("New passwords do not match.", true);
                        return;
                      }
                      setPasswordBusy(true);
                      setProfileError("");
                      try {
                        await profileService.changePassword(currentPassword, newPassword);
                        setCurrentPassword("");
                        setNewPassword("");
                        setConfirmPassword("");
                        toast("Password changed.");
                      } catch (err) {
                        setProfileError(errorMessage(err));
                        toast(errorMessage(err), true);
                      } finally {
                        setPasswordBusy(false);
                      }
                    }}
                  >
                    {profileError && <Notice tone="error">{profileError}</Notice>}
                    <Field label="Current password">
                      <Input type="password" autoComplete="current-password"
                        value={currentPassword} required
                        onChange={(e) => setCurrentPassword(e.target.value)} />
                    </Field>
                    <Field label="New password" hint="Use at least 8 characters.">
                      <Input type="password" autoComplete="new-password"
                        value={newPassword} required minLength={8} maxLength={128}
                        onChange={(e) => setNewPassword(e.target.value)} />
                    </Field>
                    <Field label="Confirm new password">
                      <Input type="password" autoComplete="new-password"
                        value={confirmPassword} required minLength={8} maxLength={128}
                        onChange={(e) => setConfirmPassword(e.target.value)} />
                    </Field>
                    <Button type="submit" variant="primary" loading={passwordBusy}
                      disabled={passwordBusy || !currentPassword || !newPassword || !confirmPassword}>
                      {passwordBusy ? "Changing password…" : "Change password"}
                    </Button>
                  </form>
                ) : (
                  <Notice>
                    This account has no local password. Continue signing in with Google. A password can only be set after the account has a verified local sign-in method.
                  </Notice>
                )}
              </div>
              <div className="security-item">
                <Icon name="panel" />
                <div>
                  <strong>Current browser session</strong>
                  <p>
                    {demo
                      ? "Sample session · Local browser state"
                      : "Active JWT session in this browser."}
                  </p>
                </div>
              </div>
              <Button
                icon="logout"
                onClick={() => {
                  if (!demo) logout();
                  navigate("/login");
                }}
              >
                {demo ? "Go to sign in" : "Sign out of this browser"}
              </Button>
            </>
          )}
          {tab === "Preferences" && (
            <>
              <Heading>Make it feel like home</Heading>
              <p className="muted">
                Choose the appearance that helps you focus.
              </p>
              <div className="theme-options">
                {["light", "dark", "system"].map((t) => (
                  <Button
                    key={t}
                    className={`theme-option ${theme === t ? "active" : ""}`}
                    onClick={() => {
                      setTheme(t);
                      localStorage.setItem("wbs:theme", t);
                      window.dispatchEvent(new Event("wbs:theme"));
                    }}
                  >
                    <div className={`theme-preview theme-${t}`}>
                      <i />
                      <span>
                        <b />
                        <b />
                        <b />
                      </span>
                    </div>
                    <span>
                      <Icon
                        name={
                          t === "light"
                            ? "sun"
                            : t === "dark"
                              ? "moon"
                              : "panel"
                        }
                        size={16}
                      />
                      {t[0].toUpperCase() + t.slice(1)}
                      {theme === t && <Icon name="check" size={15} />}
                    </span>
                  </Button>
                ))}
              </div>
              <Notice>
                Appearance is saved on this browser. Canvas object colors remain
                unchanged.
              </Notice>
              <div className="settings-section">
                <Heading level={3}>Canvas defaults</Heading>
                <p className="muted small-text">
                  Applied when you open a room canvas on this browser.
                </p>
                {(
                  [
                    ["grid", "Show grid", "Display the dot grid behind objects."],
                    ["snap", "Snap to grid", "Align objects to the grid while moving and drawing."],
                    ["layers", "Open layers panel", "Show the layers panel on wide screens."],
                  ] as const
                ).map(([key, label, hint]) => (
                  <label className="settings-toggle" key={key}>
                    <span>
                      <strong>{label}</strong>
                      <small>{hint}</small>
                    </span>
                    <input
                      type="checkbox"
                      role="switch"
                      className="switch"
                      checked={canvasPrefs[key]}
                      onChange={(e) => {
                        writeCanvasPrefs({ [key]: e.target.checked });
                        setCanvasPrefs(readCanvasPrefs());
                        toast("Canvas preference saved.");
                      }}
                    />
                  </label>
                ))}
              </div>
            </>
          )}
        </div>
      </div>
      {deleting && (
        <Confirm
          title={`Delete ${workspace?.name}?`}
          confirmLabel="Delete workspace"
          requireText={workspace?.name}
          description="All projects, rooms and canvas data in this workspace will be removed. This cannot be undone."
          onClose={() => setDeleting(false)}
          onConfirm={async () => {
            if (!workspace) return;
            try {
              await remove("workspace", workspace.id);
              setDeleting(false);
              navigate(`${base}/workspace`);
            } catch (err) {
              toast(errorMessage(err), true);
            }
          }}
        />
      )}
      {avatarConfirm && (
        <Confirm
          title="Remove your avatar?"
          description="Your profile will use the default initials avatar. This change applies everywhere your account is shown."
          confirmLabel="Remove avatar"
          onClose={() => setAvatarConfirm(false)}
          onConfirm={async () => {
            setAvatarBusy(true);
            try {
              const updated = await profileService.deleteAvatar();
              setProfile(updated);
              updateUser(updated);
              setAvatarConfirm(false);
              toast("Avatar removed.");
            } catch (err) {
              setProfileError(errorMessage(err));
              toast(errorMessage(err), true);
            } finally {
              setAvatarBusy(false);
            }
          }}
        />
      )}
    </div>
  );
}