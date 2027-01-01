CREATE TABLE notice_broadcast_notification (
    -- 개인 알림과 같은 시퀀스를 사용해 기존 알림 API의 숫자 ID를 공유한다.
    id BIGINT PRIMARY KEY DEFAULT nextval('guest_notification_id_seq'),
    -- 공지가 삭제된 뒤에도 원본 링크를 제외한 알림은 보관한다.
    notice_id BIGINT NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ GENERATED ALWAYS AS (
        ((created_at AT TIME ZONE 'UTC') + INTERVAL '90 days') AT TIME ZONE 'UTC'
    ) STORED
);

CREATE INDEX idx_notice_broadcast_expiration ON notice_broadcast_notification (expires_at);

CREATE TABLE notice_broadcast_read (
    notification_id BIGINT NOT NULL REFERENCES notice_broadcast_notification(id) ON DELETE CASCADE,
    guest_id BIGINT NOT NULL REFERENCES guest(guest_id) ON DELETE CASCADE,
    read_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (notification_id, guest_id)
);

CREATE INDEX idx_notice_broadcast_read_guest ON notice_broadcast_read (guest_id);
