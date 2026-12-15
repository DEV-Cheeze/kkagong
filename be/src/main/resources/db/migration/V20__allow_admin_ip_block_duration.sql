-- 관리자가 기간을 직접 지정할 수 있도록 24시간 제약을 유한한 만료 시각 검사로 교체한다.
ALTER TABLE ip_block DROP CONSTRAINT ip_block_duration;

ALTER TABLE ip_block ADD CONSTRAINT ip_block_duration CHECK (
    isfinite(started_at) AND isfinite(expires_at) AND expires_at > started_at
);
