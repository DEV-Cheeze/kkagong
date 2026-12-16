-- 게스트나 관련 신고가 삭제돼도 조치 기록은 유지하고 해당 참조만 해제한다.
CREATE TABLE guest_sanction (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    guest_id BIGINT REFERENCES guest(guest_id) ON DELETE SET NULL,
    report_id BIGINT REFERENCES report(id) ON DELETE SET NULL,
    type VARCHAR(32) NOT NULL,
    target_participation_id UUID,
    applied_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ,
    released_at TIMESTAMPTZ,
    CONSTRAINT guest_sanction_type CHECK (
        type IN ('WARNING', 'ROOM_KICK', 'SHARED_ROOM_RESTRICTION', 'FULL_SERVICE_RESTRICTION')
    ),
    -- 강제 퇴장은 조치 시점의 좌석 배정을 참여 ID로 식별한다.
    CONSTRAINT guest_sanction_kick_participation CHECK (
        (type = 'ROOM_KICK' AND target_participation_id IS NOT NULL)
        OR (type <> 'ROOM_KICK' AND target_participation_id IS NULL)
    ),
    -- 이용 제한의 만료 시각이 비어 있으면 무기한이며, 기간제는 적용 시각 이후에 만료된다.
    CONSTRAINT guest_sanction_expiration CHECK (
        isfinite(applied_at)
        AND (expires_at IS NULL OR (
            type IN ('SHARED_ROOM_RESTRICTION', 'FULL_SERVICE_RESTRICTION')
            AND isfinite(expires_at) AND expires_at > applied_at
        ))
    ),
    -- 이용 제한은 적용 이후부터 만료 직전까지 각 건을 수동으로 해제할 수 있다.
    CONSTRAINT guest_sanction_release_time CHECK (
        released_at IS NULL OR (
            type IN ('SHARED_ROOM_RESTRICTION', 'FULL_SERVICE_RESTRICTION')
            AND isfinite(released_at) AND released_at >= applied_at
            AND (expires_at IS NULL OR released_at < expires_at)
        )
    )
);

-- 게스트별 조치와 신고에 연결된 조치를 조회한다.
CREATE INDEX idx_guest_sanction_guest_id ON guest_sanction (guest_id);
CREATE INDEX idx_guest_sanction_report_id ON guest_sanction (report_id);

-- 조치의 적용·해제 당시 운영자 ID·역할·사유·시각을 보관한다.
CREATE TABLE guest_sanction_audit (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sanction_id BIGINT NOT NULL REFERENCES guest_sanction(id),
    actor_operator_id BIGINT NOT NULL,
    actor_role VARCHAR(16) NOT NULL,
    action VARCHAR(16) NOT NULL,
    reason TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT guest_sanction_audit_actor_role CHECK (actor_role IN ('ADMIN', 'MANAGER')),
    CONSTRAINT guest_sanction_audit_action CHECK (action IN ('APPLY', 'RELEASE')),
    CONSTRAINT guest_sanction_audit_reason_not_blank CHECK (reason ~ '[^[:space:]]'),
    -- 한 조치에서 적용과 수동 해제의 성공 이력을 각각 한 건씩 기록한다.
    CONSTRAINT guest_sanction_audit_action_once UNIQUE (sanction_id, action)
);
