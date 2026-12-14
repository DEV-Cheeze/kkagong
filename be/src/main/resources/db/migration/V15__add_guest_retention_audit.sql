-- 보관 기한 연장 당시의 운영자, 대상, 사유와 만료 시각을 기록한다.
CREATE TABLE guest_retention_audit (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_operator_id BIGINT NOT NULL,
    actor_role VARCHAR(16) NOT NULL,
    guest_id BIGINT NOT NULL,
    previous_expires_at TIMESTAMPTZ NOT NULL,
    new_expires_at TIMESTAMPTZ NOT NULL,
    reason TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT guest_retention_audit_extends_expiration CHECK (new_expires_at > previous_expires_at)
);
