-- 신고 관계자의 계정이 삭제돼도 보관할 사건 정보와 검토 기록을 유지한다.
CREATE TABLE report (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    reporter_guest_id BIGINT REFERENCES guest(guest_id) ON DELETE SET NULL,
    target_guest_id BIGINT REFERENCES guest(guest_id) ON DELETE SET NULL,
    assignee_operator_id BIGINT REFERENCES operator_account(id) ON DELETE SET NULL,
    type VARCHAR(32) NOT NULL,
    description TEXT,
    status VARCHAR(16) NOT NULL DEFAULT 'RECEIVED',
    -- 방은 메모리에 관리되므로 사건 시점의 방 ID와 공개 정보를 값으로 보관한다.
    occurred_at TIMESTAMPTZ NOT NULL,
    room_id BIGINT,
    target_nickname TEXT NOT NULL,
    public_task_title TEXT,
    internal_review TEXT,
    public_result TEXT,
    result_type VARCHAR(16),
    assigned_at TIMESTAMPTZ,
    resolved_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_modified_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT report_type CHECK (type IN (
        'OFFENSIVE_BEHAVIOR', 'INAPPROPRIATE_NICKNAME', 'INAPPROPRIATE_TASK_TITLE',
        'BUG_ABUSE', 'UNAUTHORIZED_SOFTWARE', 'OTHER'
    )),
    CONSTRAINT report_other_description_required CHECK (
        type <> 'OTHER' OR (description IS NOT NULL AND description ~ '[^[:space:]]')
    ),
    CONSTRAINT report_status CHECK (status IN ('RECEIVED', 'UNDER_REVIEW', 'RESOLVED')),
    CONSTRAINT report_result_type CHECK (result_type IN ('NO_ACTION', 'ACTION_APPLIED')),
    -- 운영자 계정 삭제 후에도 배정 시각과 처리 완료 기록은 유지한다.
    CONSTRAINT report_assignment_state CHECK (
        (status = 'RECEIVED' AND assignee_operator_id IS NULL AND assigned_at IS NULL)
        OR (status IN ('UNDER_REVIEW', 'RESOLVED') AND assigned_at IS NOT NULL)
    ),
    CONSTRAINT report_resolution_state CHECK (
        (status = 'RESOLVED' AND resolved_at IS NOT NULL AND result_type IS NOT NULL)
        OR (status <> 'RESOLVED' AND resolved_at IS NULL AND result_type IS NULL)
    )
);

CREATE INDEX idx_report_reporter_guest_id ON report (reporter_guest_id);
CREATE INDEX idx_report_target_guest_id ON report (target_guest_id);
CREATE INDEX idx_report_assignee_operator_id ON report (assignee_operator_id);

-- 증거의 저장 객체 키와 다운로드에 필요한 메타데이터를 신고에 연결한다.
CREATE TABLE report_attachment (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    report_id BIGINT NOT NULL REFERENCES report(id) ON DELETE CASCADE,
    object_key TEXT NOT NULL UNIQUE,
    original_filename TEXT NOT NULL,
    content_type TEXT NOT NULL,
    size_bytes BIGINT NOT NULL,
    attachment_order INTEGER NOT NULL,
    CONSTRAINT report_attachment_positive_size CHECK (size_bytes > 0),
    CONSTRAINT report_attachment_positive_order CHECK (attachment_order > 0),
    CONSTRAINT report_attachment_order_unique UNIQUE (report_id, attachment_order)
);
