CREATE TABLE media_cleanup_tasks (
    media_object_id UUID PRIMARY KEY REFERENCES media_objects(id) ON DELETE CASCADE,
    object_key VARCHAR(512) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL,
    reconcile_until TIMESTAMPTZ NOT NULL,
    last_error VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ,

    CONSTRAINT ck_media_cleanup_tasks_status
        CHECK (status IN ('PENDING', 'COMPLETED')),
    CONSTRAINT ck_media_cleanup_tasks_attempt_count
        CHECK (attempt_count >= 0),
    CONSTRAINT ck_media_cleanup_tasks_completed_at
        CHECK (
            (status = 'COMPLETED' AND completed_at IS NOT NULL)
            OR
            (status = 'PENDING' AND completed_at IS NULL)
        )
);

CREATE INDEX idx_media_cleanup_tasks_due
    ON media_cleanup_tasks (status, next_attempt_at)
    WHERE status = 'PENDING';
