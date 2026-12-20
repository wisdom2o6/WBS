import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
} from "react";
import type { ReactNode } from "react";
import { useLocation, useNavigate } from "react-router-dom";
import { Client } from "@stomp/stompjs";
import SockJS from "sockjs-client";
import { useAuth } from "./AuthContext";
import { useToast } from "../components/ui";
import {
  demoActivity,
  demoAssets,
  demoDocuments,
  demoMembers,
  demoNotifications,
  demoTasks,
  demoWorkspaces,
} from "../data/demo";
import { errorMessage, workspaceService } from "../services/workspace";
import { notificationService, taskService } from "../services/notificationsAndTasks";
import { permissionsFor } from "../services/permissions";
import type { Permissions, Role } from "../services/permissions";
import type {
  Activity,
  Asset,
  Document,
  Member,
  Notification,
  Task,
  Workspace,
} from "../types/workspace";

interface WorkspaceState {
  demo: boolean;
  base: string;
  workspaces: Workspace[];
  workspace?: Workspace;
  members: Member[];
  loading: boolean;
  error: string;
  selectWorkspace: (id: string) => void;
  refresh: () => Promise<void>;
  create: (
    kind: "workspace" | "project" | "room",
    name: string,
    description: string,
    parentId?: string,
  ) => Promise<void>;
  update: (
    kind: "workspace" | "project" | "room",
    id: string,
    name: string,
    description?: string,
  ) => Promise<void>;
  remove: (kind: "workspace" | "project" | "room", id: string) => Promise<void>;
  addMember: (email: string, role?: Role) => Promise<void>;
  setMembers: React.Dispatch<React.SetStateAction<Member[]>>;
  documents: Document[];
  setDocuments: React.Dispatch<React.SetStateAction<Document[]>>;
  assets: Asset[];
  setAssets: React.Dispatch<React.SetStateAction<Asset[]>>;
  tasks: Task[];
  setTasks: React.Dispatch<React.SetStateAction<Task[]>>;
  notifications: Notification[];
  setNotifications: React.Dispatch<React.SetStateAction<Notification[]>>;
  activity: Activity[];
  logActivity: (
    action: string,
    target: string,
    path: string,
    icon?: string,
  ) => void;
  /** Kept for compatibility: equals can.manageMembers. */
  canManage: boolean;
  /** Effective role of the current user in the selected workspace. */
  role: Role;
  can: Permissions;
  /** Demo only: preview the interface as another role. */
  setPreviewRole: (role: Role) => void;
  updateProjectDescription: (id: string, description: string) => void;
}
const Context = createContext<WorkspaceState | undefined>(undefined);
export function WorkspaceProvider({ children }: { children: ReactNode }) {
  const { pathname } = useLocation();
  const navigate = useNavigate();
  const { token, user } = useAuth();
  const demo = pathname.startsWith("/demo");
  const toast = useToast();
  const [workspaces, setWorkspaces] = useState<Workspace[]>(() =>
    demo ? structuredClone(demoWorkspaces) : [],
  );
  const [selectedId, setSelectedId] = useState("");
  const [previewRole, setPreviewRole] = useState<Role>("OWNER");
  const [liveMembers, setLiveMembers] = useState<{
    workspaceId?: string;
    items: Member[];
  }>({ items: [] });
  const [demoMemberships, setDemoMemberships] = useState<
    Record<string, Member[]>
  >((): Record<string, Member[]> =>
    demo
      ? {
          studio: structuredClone(demoMembers),
          personal: [structuredClone(demoMembers[0])],
        }
      : {},
  );
  const [loading, setLoading] = useState(!demo);
  const [error, setError] = useState("");
  const [documents, setDocuments] = useState<Document[]>(() =>
    demo ? structuredClone(demoDocuments) : [],
  );
  const [assets, setAssets] = useState<Asset[]>(() =>
    demo ? structuredClone(demoAssets) : [],
  );
  const [tasks, setTasks] = useState<Task[]>(() =>
    demo
      ? structuredClone(demoTasks).map((t) => ({ ...t, workspaceId: "studio" }))
      : [],
  );
  const [notifications, setNotifications] = useState<Notification[]>(() =>
    demo
      ? structuredClone(demoNotifications).map((n) => ({
          ...n,
          workspaceId: "studio",
        }))
      : [],
  );
  const [activity, setActivity] = useState<Activity[]>(() =>
    demo
      ? structuredClone(demoActivity).map((a) => ({
          ...a,
          workspaceId: "studio",
        }))
      : [],
  );
  const workspace =
    workspaces.find((w) => w.id === selectedId) || workspaces[0];
  const workspaceId = workspace?.id;
  const members = demo
    ? demoMemberships[workspace?.id || ""] || []
    : liveMembers.workspaceId === workspaceId
      ? liveMembers.items
      : [];
  const setMembers: WorkspaceState["setMembers"] = (action) => {
    if (demo && workspace)
      setDemoMemberships((prev) => ({
        ...prev,
        [workspace.id]:
          typeof action === "function"
            ? action(prev[workspace.id] || [])
            : action,
      }));
    else
      setLiveMembers((prev) => ({
        workspaceId,
        items:
          typeof action === "function"
            ? action(prev.workspaceId === workspaceId ? prev.items : [])
            : action,
      }));
  };
  const refresh = useCallback(async () => {
    if (demo) return;
    setLoading(true);
    setError("");
    try {
      setWorkspaces(await workspaceService.list());
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setLoading(false);
    }
  }, [demo]);
  const silentRefresh = useCallback(
    async (targetWorkspaceId?: string) => {
      if (demo || !token) return;
      const wsId = targetWorkspaceId || workspaceId;
      try {
        const nextWorkspaces = await workspaceService.list();
        setWorkspaces(nextWorkspaces);
        const activeId =
          wsId && nextWorkspaces.some((w) => w.id === wsId)
            ? wsId
            : nextWorkspaces[0]?.id;
        if (activeId) {
          const [nextMembers, nextNotifs, nextTasks] = await Promise.allSettled([
            workspaceService.members(activeId),
            notificationService.list(activeId),
            taskService.list(activeId),
          ]);
          if (nextMembers.status === "fulfilled") {
            setLiveMembers({ workspaceId: activeId, items: nextMembers.value });
          }
          if (nextNotifs.status === "fulfilled") {
            setNotifications((prev) => [
              ...prev.filter((n) => n.workspaceId !== activeId),
              ...nextNotifs.value,
            ]);
          }
          if (nextTasks.status === "fulfilled") {
            setTasks((prev) => [
              ...prev.filter((t) => t.workspaceId !== activeId),
              ...nextTasks.value,
            ]);
          }
        }
      } catch {
        // Ignore transient background refresh failures so UI stays responsive.
      }
    },
    [demo, token, workspaceId],
  );
  useEffect(() => {
    if (demo || !token) return;
    let lastSync = 0;
    const triggerSync = () => {
      if (document.visibilityState === "hidden" || !navigator.onLine) return;
      const now = Date.now();
      if (now - lastSync < 2000) return;
      lastSync = now;
      void silentRefresh();
    };
    const interval = window.setInterval(triggerSync, 15000);
    const onVisible = () => {
      if (document.visibilityState === "visible") triggerSync();
    };
    window.addEventListener("focus", triggerSync);
    window.addEventListener("online", triggerSync);
    document.addEventListener("visibilitychange", onVisible);
    return () => {
      window.clearInterval(interval);
      window.removeEventListener("focus", triggerSync);
      window.removeEventListener("online", triggerSync);
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [demo, token, silentRefresh]);
  const silentRefreshRef = useRef(silentRefresh);
  silentRefreshRef.current = silentRefresh;
  useEffect(() => {
    if (demo || !token) return;
    const apiOrigin = (import.meta.env.VITE_API_URL || "http://localhost:8080").replace(/\/$/, "");
    const client = new Client({
      webSocketFactory: () => new SockJS(`${apiOrigin}/ws-visual-workspace`),
      connectHeaders: { Authorization: `Bearer ${token}` },
      reconnectDelay: 3000,
      onConnect: () => {
        void silentRefreshRef.current();
        client.subscribe("/user/queue/access-revoked", (frame) => {
          let event: { event?: string; scope?: string; resourceId?: string };
          try {
            event = JSON.parse(frame.body);
          } catch {
            toast("Received an invalid access update from the server.", true);
            return;
          }
          void (async () => {
            await silentRefreshRef.current();
            if (event.event === "access-revoked") {
              toast(`Your ${event.scope || "resource"} access was removed.`);
              navigate("/workspace");
            } else if (event.scope === "workspace" && event.resourceId) {
              try {
                const nextMembers = await workspaceService.members(event.resourceId);
                setLiveMembers({ workspaceId: event.resourceId, items: nextMembers });
              } catch (err) {
                setLiveMembers({ items: [] });
                toast(errorMessage(err), true);
              }
            }
          })();
        });
        client.subscribe("/user/queue/notifications", (frame) => {
          let incoming: Notification;
          try {
            incoming = JSON.parse(frame.body) as Notification;
          } catch {
            return;
          }
          setNotifications((prev) => {
            if (prev.some((n) => n.id === incoming.id)) return prev;
            return [incoming, ...prev];
          });
          const prefix = incoming.priority === "IMPORTANT" ? "Thông báo quan trọng: " : "";
          toast(`${prefix}${incoming.title}`);
          if (
            (incoming.type === "TASK_ASSIGNED" || incoming.type === "TASK_COMPLETED") &&
            incoming.workspaceId
          ) {
            void taskService
              .list(incoming.workspaceId)
              .then((list) => {
                setTasks((prev) => [
                  ...prev.filter((t) => t.workspaceId !== incoming.workspaceId),
                  ...list,
                ]);
              })
              .catch(() => {
                // ignore background refresh error
              });
          }
        });
      },
    });
    client.activate();
    return () => {
      void client.deactivate();
    };
  }, [demo, token, toast, navigate]);
  useEffect(() => {
    if (demo || !token) return;
    let active = true;
    workspaceService
      .list()
      .then((data) => {
        if (active) {
          setWorkspaces(data);
          setLoading(false);
        }
      })
      .catch((err) => {
        if (active) {
          setError(errorMessage(err));
          setLoading(false);
        }
      });
    return () => {
      active = false;
    };
  }, [demo, token]);
  useEffect(() => {
    if (!workspaceId || demo) return;
    let active = true;
    workspaceService
      .members(workspaceId)
      .then((data) => {
        if (active) setLiveMembers({ workspaceId, items: data });
      })
      .catch((err) => {
        if (active) toast(errorMessage(err), true);
      });
    notificationService
      .list(workspaceId)
      .then((data) => {
        if (active) {
          setNotifications((prev) => [
            ...prev.filter((n) => n.workspaceId !== workspaceId),
            ...data,
          ]);
        }
      })
      .catch(() => {
        // ignore if notifications endpoint is not yet migrated on remote server
      });
    taskService
      .list(workspaceId)
      .then((data) => {
        if (active) {
          setTasks((prev) => [
            ...prev.filter((t) => t.workspaceId !== workspaceId),
            ...data,
          ]);
        }
      })
      .catch(() => {
        // ignore if tasks endpoint is not yet migrated on remote server
      });
    return () => {
      active = false;
    };
  }, [demo, workspaceId, toast]);
  const logActivity = (
    action: string,
    target: string,
    path: string,
    icon = "plus",
  ) =>
    setActivity((prev) => [
      {
        id: crypto.randomUUID(),
        workspaceId: workspace?.id,
        actor: demo ? "Alex Morgan" : user?.fullName || "You",
        action,
        target,
        path,
        time: "Just now",
        icon,
      },
      ...prev,
    ]);
  const create: WorkspaceState["create"] = async (
    kind,
    name,
    description,
    parentId,
  ) => {
    if (!name.trim()) throw new Error("Please enter a name.");
    if (kind !== "workspace" && !parentId)
      throw new Error(
        `Select a ${kind === "room" ? "project" : "workspace"} first.`,
      );
    if (demo) {
      const id = crypto.randomUUID();
      setWorkspaces((prev) =>
        kind === "workspace"
          ? [
              ...prev,
              { id, name, description, projects: [], currentUserRole: "OWNER" },
            ]
          : prev.map((w) => ({
              ...w,
              projects:
                kind === "project" && w.id === parentId
                  ? [
                      ...w.projects,
                      {
                        id,
                        workspaceId: w.id,
                        name,
                        description,
                        createdByName: "Alex Morgan",
                        createdAt: new Date().toISOString(),
                        rooms: [],
                      },
                    ]
                  : w.projects.map((p) =>
                      p.id === parentId
                        ? {
                            ...p,
                            rooms: [
                              ...p.rooms,
                              { id, projectId: p.id, name, description },
                            ],
                          }
                        : p,
                    ),
            })),
      );
      if (kind === "workspace") {
        setSelectedId(id);
        setDemoMemberships((prev) => ({
          ...prev,
          [id]: [structuredClone(demoMembers[0])],
        }));
      }
    } else {
      if (kind === "workspace")
        await workspaceService.createWorkspace(name, description);
      else if (kind === "project")
        await workspaceService.createProject(parentId!, name, description);
      else await workspaceService.createRoom(parentId!, name, description);
      await refresh();
    }
    logActivity(
      "created",
      name,
      kind === "workspace" ? "/workspace" : "/projects",
    );
    toast(
      `${kind[0].toUpperCase() + kind.slice(1)} created${demo ? " in demo" : ""}.`,
    );
  };
  const update: WorkspaceState["update"] = async (
    kind,
    id,
    name,
    description,
  ) => {
    if (!name.trim()) throw new Error("Name cannot be empty.");
    if (!demo) {
      await workspaceService.update(kind, id, name, description);
      await refresh();
    } else
      setWorkspaces((prev) =>
        prev.map((w) =>
          kind === "workspace" && w.id === id
            ? { ...w, name, description: description ?? w.description }
            : {
                ...w,
                projects: w.projects.map((p) =>
                  kind === "project" && p.id === id
                    ? { ...p, name, description: description ?? p.description }
                    : {
                        ...p,
                        rooms: p.rooms.map((r) =>
                          kind === "room" && r.id === id
                            ? {
                                ...r,
                                name,
                                description: description ?? r.description,
                              }
                            : r,
                        ),
                      },
                ),
              },
        ),
      );
    toast("Changes saved.");
  };
  const remove: WorkspaceState["remove"] = async (kind, id) => {
    if (!demo) {
      await workspaceService.remove(kind, id);
      await refresh();
    } else
      setWorkspaces((prev) =>
        prev
          .filter((w) => kind !== "workspace" || w.id !== id)
          .map((w) => ({
            ...w,
            projects: w.projects
              .filter((p) => kind !== "project" || p.id !== id)
              .map((p) => ({
                ...p,
                rooms: p.rooms.filter((r) => kind !== "room" || r.id !== id),
              })),
          })),
      );
    toast(`${kind} deleted.`);
  };
  const addMember = async (email: string, role: Role = "MEMBER") => {
    if (!workspace) throw new Error("Select a workspace first.");
    if (demo)
      setMembers((prev) => [
        ...prev,
        {
          userId: crypto.randomUUID(),
          username: email.split("@")[0],
          fullName: email
            .split("@")[0]
            .replace(/[._-]+/g, " ")
            .replace(/\b\w/g, (c) => c.toUpperCase()),
          email,
          role,
          joinedAt: new Date().toISOString(),
        },
      ]);
    else {
      await workspaceService.addMember(workspace.id, email, role);
      setMembers(await workspaceService.members(workspace.id));
    }
    toast(
      demo
        ? "Sample member added. No invitation was sent."
        : "Existing user added to workspace.",
    );
  };
  const role: Role = demo
    ? previewRole
    : workspace?.currentUserRole || "MEMBER";
  const can = permissionsFor(role);
  const updateProjectDescription = (id: string, description: string) =>
    setWorkspaces((prev) =>
      prev.map((w) => ({
        ...w,
        projects: w.projects.map((p) =>
          p.id === id ? { ...p, description } : p,
        ),
      })),
    );
  return (
    <Context.Provider
      value={{
        demo,
        base: demo ? "/demo" : "",
        workspaces,
        workspace,
        members,
        loading,
        error,
        selectWorkspace: setSelectedId,
        refresh,
        create,
        update,
        remove,
        addMember,
        setMembers,
        documents,
        setDocuments,
        assets,
        setAssets,
        tasks: tasks.filter((t) => t.workspaceId === workspace?.id),
        setTasks,
        notifications: notifications.filter(
          (n) => n.workspaceId === workspace?.id,
        ),
        setNotifications,
        activity: activity.filter((a) => a.workspaceId === workspace?.id),
        logActivity,
        canManage: can.manageMembers,
        role,
        can,
        setPreviewRole,
        updateProjectDescription,
      }}
    >
      {children}
    </Context.Provider>
  );
}
export function useWorkspace() {
  const value = useContext(Context);
  if (!value) throw new Error("WorkspaceProvider required");
  return value;
}
