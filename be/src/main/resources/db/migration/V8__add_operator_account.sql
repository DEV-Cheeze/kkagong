CREATE TABLE operator_account (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    login_id TEXT NOT NULL UNIQUE,
    password_hash TEXT NOT NULL,
    role VARCHAR(16) NOT NULL CHECK (role IN ('ADMIN', 'MANAGER')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_modified_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 최초 관리자 등록 완료 이력을 운영자 계정과 별도로 보관한다.
CREATE TABLE operator_account_bootstrap (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    registered_at TIMESTAMPTZ
);

INSERT INTO operator_account_bootstrap (id) VALUES (1);
