-- 가입과 재방문에 성공했을 때 수집한 최신 IP를 게스트별 한 행으로 보관한다.
CREATE TABLE guest_last_access_ip (
    guest_id BIGINT PRIMARY KEY REFERENCES guest(guest_id) ON DELETE CASCADE,
    ip_address INET NOT NULL,
    collected_at TIMESTAMPTZ NOT NULL
);

-- 수집 시각으로 보관 기한에 도달한 IP를 찾는다.
CREATE INDEX idx_guest_last_access_ip_collected_at ON guest_last_access_ip (collected_at);
