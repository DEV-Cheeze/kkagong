-- 차단 규칙은 주소를 기준으로 보관해 게스트 자료 삭제와 독립적으로 유지한다.
CREATE TABLE ip_block (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    ip_address INET NOT NULL,
    started_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    released_at TIMESTAMPTZ,
    CONSTRAINT ip_block_single_address CHECK (
        (family(ip_address) = 4 AND masklen(ip_address) = 32)
        OR (family(ip_address) = 6 AND masklen(ip_address) = 128)
    ),
    CONSTRAINT ip_block_duration CHECK (
        expires_at > started_at AND expires_at <= started_at + INTERVAL '24 hours'
    ),
    CONSTRAINT ip_block_release_time CHECK (
        released_at IS NULL OR (released_at >= started_at AND released_at < expires_at)
    )
);

-- 수동 해제되지 않은 규칙을 주소와 만료 시각으로 조회한다.
CREATE INDEX idx_ip_block_unreleased_address_expiration
    ON ip_block (ip_address, expires_at) WHERE released_at IS NULL;

-- 차단·수동 해제 당시의 운영자, 사유와 변경 전후 상태를 기록한다.
CREATE TABLE ip_block_audit (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    ip_block_id BIGINT NOT NULL REFERENCES ip_block(id),
    actor_operator_id BIGINT NOT NULL,
    actor_role VARCHAR(16) NOT NULL,
    action VARCHAR(16) NOT NULL,
    previous_blocked BOOLEAN NOT NULL,
    new_blocked BOOLEAN NOT NULL,
    previous_expires_at TIMESTAMPTZ,
    new_expires_at TIMESTAMPTZ NOT NULL,
    reason TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ip_block_audit_transition CHECK (
        (action = 'BLOCK' AND NOT previous_blocked AND new_blocked AND previous_expires_at IS NULL)
        OR (action = 'RELEASE' AND previous_blocked AND NOT new_blocked
            AND previous_expires_at IS NOT NULL AND previous_expires_at = new_expires_at)
    )
);

-- 규칙별로 차단과 수동 해제 이력을 처리 시각 순서로 조회한다.
CREATE INDEX idx_ip_block_audit_rule_created_at ON ip_block_audit (ip_block_id, created_at);
