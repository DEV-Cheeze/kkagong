-- 표본 시각의 분을 키로 사용해 서비스 전체 관측값을 분당 한 행씩 저장한다.
CREATE TABLE service_activity_sample (
    sampled_at TIMESTAMPTZ PRIMARY KEY,
    open_room_count INTEGER NOT NULL CHECK (open_room_count >= 0),
    connected_guest_count BIGINT NOT NULL CHECK (connected_guest_count >= 0)
);
