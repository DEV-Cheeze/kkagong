ALTER TABLE notice ADD COLUMN view_count BIGINT NOT NULL DEFAULT 0 CHECK (view_count >= 0);

CREATE TABLE notice_read (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    notice_id BIGINT NOT NULL REFERENCES notice(id) ON DELETE CASCADE,
    guest_id BIGINT REFERENCES guest(guest_id) ON DELETE CASCADE,
    browser_id UUID,
    read_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK ((guest_id IS NULL) <> (browser_id IS NULL)),
    UNIQUE (notice_id, guest_id),
    UNIQUE (notice_id, browser_id)
);

CREATE INDEX idx_notice_read_guest_id ON notice_read (guest_id) WHERE guest_id IS NOT NULL;
