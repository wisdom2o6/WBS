CREATE TABLE IF NOT EXISTS app_notifications (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL,
    recipient_id UUID NOT NULL,
    sender_id UUID,
    sender_name VARCHAR(255) NOT NULL,
    type VARCHAR(40) NOT NULL DEFAULT 'ANNOUNCEMENT',
    priority VARCHAR(20) NOT NULL DEFAULT 'NORMAL',
    title VARCHAR(255) NOT NULL,
    detail TEXT NOT NULL,
    path VARCHAR(500) NOT NULL DEFAULT '/notifications',
    related_task_id UUID,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_app_notifications_ws_recipient
    ON app_notifications (workspace_id, recipient_id, created_at DESC);

CREATE TABLE IF NOT EXISTS workspace_tasks (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL,
    project_id UUID,
    project_name VARCHAR(255),
    title VARCHAR(255) NOT NULL,
    description TEXT,
    assignee_id UUID,
    assignee_name VARCHAR(255),
    created_by_id UUID NOT NULL,
    created_by_name VARCHAR(255) NOT NULL,
    due_date VARCHAR(40),
    priority VARCHAR(20) NOT NULL DEFAULT 'NORMAL',
    status VARCHAR(30) NOT NULL DEFAULT 'OPEN',
    completion_note TEXT,
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_workspace_tasks_ws_created
    ON workspace_tasks (workspace_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_workspace_tasks_assignee
    ON workspace_tasks (workspace_id, assignee_id);
