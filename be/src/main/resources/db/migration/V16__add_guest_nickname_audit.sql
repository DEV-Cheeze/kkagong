-- 게스트 삭제 이후에도 운영 조치 당시의 식별자와 닉네임을 조회할 수 있도록 보관한다.
CREATE TABLE guest_nickname_audit (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_operator_id BIGINT NOT NULL,
    actor_role VARCHAR(16) NOT NULL,
    guest_id BIGINT NOT NULL,
    action VARCHAR(16) NOT NULL,
    previous_nickname TEXT NOT NULL,
    new_nickname TEXT NOT NULL,
    reason TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT guest_nickname_audit_action CHECK (action IN ('CHANGE', 'RESET'))
);
