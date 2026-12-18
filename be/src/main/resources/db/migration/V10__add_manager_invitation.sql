-- 운영 계정당 마지막 초대만 보관하며 연결된 계정을 삭제하면 초대도 정리한다.
CREATE TABLE manager_invitation (
    operator_id BIGINT PRIMARY KEY REFERENCES operator_account(id) ON DELETE CASCADE,
    issued_by_operator_id BIGINT NOT NULL,
    code_hash VARCHAR(64) NOT NULL UNIQUE,
    session_version BIGINT NOT NULL,
    issued_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ
);
