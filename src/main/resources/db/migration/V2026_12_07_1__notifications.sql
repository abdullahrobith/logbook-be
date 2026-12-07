-- Notifikasi in-app untuk pengguna (pengingat isi logbook, keputusan review, dll).
CREATE TABLE IF NOT EXISTS notifications (
    id            BIGSERIAL PRIMARY KEY,
    user_id       BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    actor_user_id BIGINT       NULL REFERENCES users (id) ON DELETE SET NULL,
    daily_log_id  BIGINT       NULL REFERENCES daily_logs (id) ON DELETE CASCADE,
    log_date      DATE         NULL,
    type          VARCHAR(40)  NOT NULL,
    title         VARCHAR(160) NOT NULL,
    message       TEXT         NOT NULL,
    link          VARCHAR(255) NULL,
    is_read       BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_notifications_user_created
    ON notifications (user_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_notifications_user_unread
    ON notifications (user_id, is_read) WHERE is_read = FALSE;

CREATE UNIQUE INDEX IF NOT EXISTS uq_notifications_reminder_per_day
    ON notifications (user_id, type, log_date)
    WHERE type = 'REMINDER_LOGBOOK' AND log_date IS NOT NULL;
