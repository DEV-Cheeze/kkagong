-- 원본 IP 열람 당시의 운영자, 대상, 사유와 열람 시각을 기록한다.
CREATE TABLE guest_ip_reveal_audit (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_operator_id BIGINT NOT NULL,
    actor_role VARCHAR(16) NOT NULL,
    guest_id BIGINT NOT NULL,
    reason TEXT NOT NULL,
    viewed_at TIMESTAMPTZ NOT NULL
);
