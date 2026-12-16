ALTER TABLE guest_sanction
    ADD COLUMN expiration_checked BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN access_scope_after_release VARCHAR(16),
    ADD CONSTRAINT guest_sanction_release_access_scope CHECK (
        access_scope_after_release IS NULL OR access_scope_after_release IN ('PRIVATE_STUDY', 'FULL_ACCESS')
    );

-- 기능 도입 전에 이미 끝난 제한은 과거 해제 알림을 소급 발행하지 않는다.
UPDATE guest_sanction SET expiration_checked = TRUE
WHERE guest_id IS NOT NULL AND released_at IS NULL AND expires_at <= CURRENT_TIMESTAMP;

-- 만료 알림을 아직 판정하지 않은 기간제 제한만 시간순으로 찾는다.
CREATE INDEX idx_guest_sanction_expiration_pending ON guest_sanction (expires_at, guest_id)
    WHERE guest_id IS NOT NULL AND released_at IS NULL AND expires_at IS NOT NULL AND NOT expiration_checked;
