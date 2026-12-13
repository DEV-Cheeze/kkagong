-- 게스트별 운영 계정을 하나로 제한하고 게스트 삭제 시 연결된 계정을 정리한다.
ALTER TABLE operator_account
    ADD COLUMN guest_id BIGINT UNIQUE REFERENCES guest(guest_id) ON DELETE CASCADE;

-- 매니저 권한 부여와 별도 운영 자격 증명 등록을 각각 처리한다.
ALTER TABLE operator_account ALTER COLUMN login_id DROP NOT NULL;
ALTER TABLE operator_account ALTER COLUMN password_hash DROP NOT NULL;
ALTER TABLE operator_account ADD CONSTRAINT operator_account_credentials_pair CHECK (
    (login_id IS NOT NULL AND password_hash IS NOT NULL)
    OR (login_id IS NULL AND password_hash IS NULL AND role = 'MANAGER' AND guest_id IS NOT NULL)
);

ALTER TABLE operator_account ADD COLUMN enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE operator_account ADD COLUMN session_version BIGINT NOT NULL DEFAULT 0;

-- 운영 이력은 대상 계정 삭제 뒤에도 조회할 수 있도록 당시 식별자와 역할을 저장한다.
CREATE TABLE operator_role_audit (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_operator_id BIGINT NOT NULL,
    actor_role VARCHAR(16) NOT NULL,
    guest_id BIGINT NOT NULL,
    previous_role VARCHAR(16) NOT NULL,
    new_role VARCHAR(16) NOT NULL,
    reason TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);
