-- 관리자 삭제가 커밋되면 당시 운영자·대상 식별자, 사유와 시각만 남긴다.
-- 두 식별자는 계정 삭제 이후에도 감사 이력을 보존하도록 외래 키로 연결하지 않는다.
CREATE TABLE guest_deletion_audit (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_operator_id BIGINT NOT NULL,
    actor_role VARCHAR(16) NOT NULL,
    guest_id BIGINT NOT NULL,
    reason TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT guest_deletion_audit_admin_only CHECK (actor_role = 'ADMIN'),
    CONSTRAINT guest_deletion_audit_reason_not_blank CHECK (reason ~ '[^[:space:]]')
);
