DO $$
BEGIN
    -- Hibernate creates the initial schema for a new database after Flyway runs.
    -- Existing installations already have these tables and receive the upgrade here.
    IF to_regclass('users') IS NOT NULL THEN
        ALTER TABLE users
            ADD COLUMN IF NOT EXISTS auth_provider VARCHAR(20) NOT NULL DEFAULT 'LEGACY',
            ADD COLUMN IF NOT EXISTS avatar_public_id VARCHAR(255);
        ALTER TABLE users ALTER COLUMN password_hash DROP NOT NULL;
    END IF;

    IF to_regclass('rooms') IS NOT NULL AND to_regclass('users') IS NOT NULL THEN
        CREATE TABLE IF NOT EXISTS room_members (
            room_id UUID NOT NULL REFERENCES rooms(id) ON DELETE CASCADE,
            user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
            role VARCHAR(20) NOT NULL DEFAULT 'MEMBER'
                CHECK (role IN ('OWNER', 'MEMBER', 'VIEWER')),
            source VARCHAR(20) NOT NULL DEFAULT 'ROOM'
                CHECK (source IN ('ROOM', 'PROJECT')),
            blocked BOOLEAN NOT NULL DEFAULT FALSE,
            joined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
            PRIMARY KEY (room_id, user_id)
        );

        ALTER TABLE room_members
            ADD COLUMN IF NOT EXISTS role VARCHAR(20),
            ADD COLUMN IF NOT EXISTS source VARCHAR(20),
            ADD COLUMN IF NOT EXISTS blocked BOOLEAN,
            ADD COLUMN IF NOT EXISTS joined_at TIMESTAMPTZ;

        UPDATE room_members SET role = 'MEMBER' WHERE role IS NULL;
        UPDATE room_members SET source = 'ROOM' WHERE source IS NULL;
        UPDATE room_members SET blocked = FALSE WHERE blocked IS NULL;
        UPDATE room_members SET joined_at = NOW() WHERE joined_at IS NULL;

        ALTER TABLE room_members
            ALTER COLUMN role SET DEFAULT 'MEMBER',
            ALTER COLUMN role SET NOT NULL,
            ALTER COLUMN source SET DEFAULT 'ROOM',
            ALTER COLUMN source SET NOT NULL,
            ALTER COLUMN blocked SET DEFAULT FALSE,
            ALTER COLUMN blocked SET NOT NULL,
            ALTER COLUMN joined_at SET DEFAULT NOW(),
            ALTER COLUMN joined_at SET NOT NULL;

        CREATE INDEX IF NOT EXISTS idx_room_members_user ON room_members(user_id);
    END IF;

    -- Preserve existing room access through explicit project assignments.
    IF to_regclass('room_members') IS NOT NULL
            AND to_regclass('rooms') IS NOT NULL
            AND to_regclass('project_members') IS NOT NULL THEN
        INSERT INTO room_members (room_id, user_id, role, source, blocked, joined_at)
        SELECT r.id, pm.user_id, COALESCE(pm.role, 'MEMBER'), 'PROJECT', FALSE, NOW()
        FROM rooms r
        JOIN project_members pm ON pm.project_id = r.project_id
        ON CONFLICT (room_id, user_id) DO NOTHING;
    END IF;
END $$;
