-- 게스트의 날짜별 누적 집중시간
CREATE TABLE daily_focus (
    guest_id BIGINT NOT NULL REFERENCES guest(guest_id) ON DELETE CASCADE, -- 집중 기록의 소유 게스트
    focus_date DATE NOT NULL,                            -- 실제 집중한 날짜(한국 시간 기준)
    total_focus_ms BIGINT NOT NULL,                      -- 해당 날짜에 DB까지 반영된 누적 집중시간(밀리초)
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP, -- 게스트 생성 시각
    last_modified_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP, -- 게스트 최근 정보 변경 시각
    PRIMARY KEY (guest_id, focus_date)                     -- 게스트당 하루에 집계 한 행
);
