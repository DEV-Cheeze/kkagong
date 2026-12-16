CREATE TABLE guest_notification (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    guest_id BIGINT NOT NULL REFERENCES guest(guest_id) ON DELETE CASCADE,
    type VARCHAR(32) NOT NULL,
    -- 원본 ID는 이벤트 중복 판정에 쓰고, 원본 삭제 뒤에도 알림을 보관할 수 있도록 외래 키를 두지 않는다.
    source_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    read_at TIMESTAMPTZ,
    -- UTC 기준으로 계산해 데이터베이스 세션 시간대와 관계없이 생성 후 90일에 만료된다.
    expires_at TIMESTAMPTZ GENERATED ALWAYS AS (
        ((created_at AT TIME ZONE 'UTC') + INTERVAL '90 days') AT TIME ZONE 'UTC'
    ) STORED,
    CONSTRAINT guest_notification_type CHECK (type IN (
        'INQUIRY_RECEIVED', 'INQUIRY_ANSWERED', 'REPORT_RECEIVED', 'REPORT_RESOLVED',
        'SANCTION_APPLIED', 'SANCTION_RELEASED'
    )),
    CONSTRAINT guest_notification_source_positive CHECK (source_id > 0),
    CONSTRAINT guest_notification_read_after_creation CHECK (read_at >= created_at),
    CONSTRAINT guest_notification_unique_event UNIQUE (guest_id, type, source_id)
);

-- 알림함의 최신순 목록, 미확인 수, 만료 배치의 조회 경로를 지원한다.
CREATE INDEX idx_guest_notification_list ON guest_notification (guest_id, created_at DESC, id DESC);
CREATE INDEX idx_guest_notification_unread ON guest_notification (guest_id, expires_at) WHERE read_at IS NULL;
CREATE INDEX idx_guest_notification_expiration ON guest_notification (expires_at, id);
