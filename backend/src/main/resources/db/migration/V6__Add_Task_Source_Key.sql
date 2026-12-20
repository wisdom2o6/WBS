ALTER TABLE workspace_tasks
    ADD COLUMN IF NOT EXISTS source_key VARCHAR(255);

CREATE UNIQUE INDEX IF NOT EXISTS uq_workspace_tasks_ws_source_key
    ON workspace_tasks (workspace_id, source_key)
    WHERE source_key IS NOT NULL;
