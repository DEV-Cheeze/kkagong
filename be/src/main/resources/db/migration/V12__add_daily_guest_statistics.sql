-- 계정 삭제 이후에도 날짜별 발급 합계는 계속 보관한다.
CREATE TABLE daily_guest_issuance (
    stat_date DATE PRIMARY KEY,
    issued_count BIGINT NOT NULL CHECK (issued_count >= 0)
);

-- 재방문 합계는 일별 운영 통계 보관 기간을 적용한다.
CREATE TABLE daily_guest_revisit (
    stat_date DATE PRIMARY KEY,
    revisit_count BIGINT NOT NULL CHECK (revisit_count >= 0)
);
