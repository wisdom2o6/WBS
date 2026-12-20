DO $$
BEGIN
    IF to_regclass('canvas_objects') IS NOT NULL THEN
        ALTER TABLE canvas_objects
            ADD COLUMN IF NOT EXISTS payload_json TEXT,
            ADD COLUMN IF NOT EXISTS created_at TIMESTAMPTZ;

        IF EXISTS (
            SELECT 1
            FROM information_schema.columns
            WHERE table_schema = current_schema()
              AND table_name = 'canvas_objects'
              AND column_name = 'data_json'
        ) THEN
            UPDATE canvas_objects
            SET payload_json = data_json
            WHERE payload_json IS NULL AND data_json IS NOT NULL;

            ALTER TABLE canvas_objects
                ALTER COLUMN data_json DROP NOT NULL;
        END IF;

        IF EXISTS (
            SELECT 1
            FROM information_schema.columns
            WHERE table_schema = current_schema()
              AND table_name = 'canvas_objects'
              AND column_name = 'updated_at'
        ) THEN
            UPDATE canvas_objects
            SET created_at = updated_at
            WHERE created_at IS NULL AND updated_at IS NOT NULL;
        END IF;

        UPDATE canvas_objects
        SET payload_json = '{}'
        WHERE payload_json IS NULL;

        UPDATE canvas_objects
        SET created_at = NOW()
        WHERE created_at IS NULL;

        ALTER TABLE canvas_objects
            ALTER COLUMN payload_json SET NOT NULL,
            ALTER COLUMN created_at SET DEFAULT NOW();
    END IF;
END $$;
