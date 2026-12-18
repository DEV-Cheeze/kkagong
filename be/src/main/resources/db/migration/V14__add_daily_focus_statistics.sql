-- 개인 기록에서 계산한 서울 날짜별 인원과 집중시간 합계를 보관한다.
CREATE TABLE daily_focus_statistics (
    stat_date DATE PRIMARY KEY,
    qualified_guest_count BIGINT NOT NULL CHECK (qualified_guest_count >= 0),
    total_focus_ms BIGINT NOT NULL CHECK (total_focus_ms >= 0),
    as_of TIMESTAMPTZ NOT NULL,
    finalized_at TIMESTAMPTZ NOT NULL
);

-- 게스트 전체의 일별 집계는 원본의 날짜 범위로 조회한다.
CREATE INDEX idx_daily_focus_focus_date ON daily_focus (focus_date);
