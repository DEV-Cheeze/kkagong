-- 서울 날짜마다 두 지표의 최고값과 각각의 관측 시각을 보관한다.
CREATE TABLE daily_service_activity_peak (
    stat_date DATE PRIMARY KEY,
    peak_open_room_count INTEGER NOT NULL CHECK (peak_open_room_count >= 0),
    peak_open_room_at TIMESTAMPTZ NOT NULL,
    peak_connected_guest_count BIGINT NOT NULL CHECK (peak_connected_guest_count >= 0),
    peak_connected_guest_at TIMESTAMPTZ NOT NULL
);

-- 남아 있는 분 표본의 서울 날짜를 연결의 시간대와 독립적으로 계산한다.
INSERT INTO daily_service_activity_peak (
    stat_date, peak_open_room_count, peak_open_room_at,
    peak_connected_guest_count, peak_connected_guest_at
)
WITH dated_samples AS (
    SELECT CAST(TO_CHAR(sampled_at AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD') AS DATE) AS stat_date,
           sampled_at, open_room_count, connected_guest_count
    FROM service_activity_sample
), ranked_samples AS (
    -- 최고값이 여러 번 관측되면 가장 이른 표본을 지표별로 선택한다.
    SELECT stat_date, sampled_at, open_room_count, connected_guest_count,
           ROW_NUMBER() OVER (
               PARTITION BY stat_date ORDER BY open_room_count DESC, sampled_at ASC
           ) AS room_rank,
           ROW_NUMBER() OVER (
               PARTITION BY stat_date ORDER BY connected_guest_count DESC, sampled_at ASC
           ) AS guest_rank
    FROM dated_samples
)
SELECT rooms.stat_date, rooms.open_room_count, rooms.sampled_at,
       guests.connected_guest_count, guests.sampled_at
FROM ranked_samples rooms
JOIN ranked_samples guests ON guests.stat_date = rooms.stat_date AND guests.guest_rank = 1
WHERE rooms.room_rank = 1;
