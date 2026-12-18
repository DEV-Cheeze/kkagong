-- 해제 요청 시각과 커밋 뒤 이용 범위를 판정한 시각을 구분한다.
ALTER TABLE guest_sanction ADD COLUMN release_observed_at TIMESTAMPTZ;

-- 기존 수동 해제는 이미 처리되었으므로 새로 판정하거나 알리지 않는다.
UPDATE guest_sanction SET release_observed_at = released_at WHERE released_at IS NOT NULL;

ALTER TABLE guest_sanction ADD CONSTRAINT guest_sanction_release_observation CHECK (
    release_observed_at IS NULL OR (released_at IS NOT NULL AND release_observed_at >= released_at)
);

CREATE INDEX idx_guest_sanction_manual_release_pending ON guest_sanction (guest_id)
    WHERE guest_id IS NOT NULL AND released_at IS NOT NULL AND release_observed_at IS NULL;

-- 수동 해제가 커밋되기 전에 자기 만료 시각에 도달한 제한은 자동 만료로 판정한다.
DROP INDEX idx_guest_sanction_expiration_pending;
CREATE INDEX idx_guest_sanction_expiration_pending ON guest_sanction (expires_at, guest_id)
    WHERE guest_id IS NOT NULL AND expires_at IS NOT NULL AND NOT expiration_checked
      AND (released_at IS NULL OR release_observed_at >= expires_at);
