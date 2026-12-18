-- 보관 승인·파기 감사와 같은 UTC 달력 1년 기준을 기존·신규 제재 및 삭제 감사에도 적용한다.
ALTER TABLE guest_sanction_audit ADD COLUMN expires_at TIMESTAMPTZ GENERATED ALWAYS AS (
    ((created_at AT TIME ZONE 'UTC') + INTERVAL '1 year') AT TIME ZONE 'UTC'
) STORED;

ALTER TABLE guest_deletion_audit ADD COLUMN expires_at TIMESTAMPTZ GENERATED ALWAYS AS (
    ((created_at AT TIME ZONE 'UTC') + INTERVAL '1 year') AT TIME ZONE 'UTC'
) STORED;

-- 만료 시각과 ID 순으로 삭제 청크를 조회한다.
CREATE INDEX idx_guest_sanction_audit_expiration ON guest_sanction_audit (expires_at, id);
CREATE INDEX idx_guest_deletion_audit_expiration ON guest_deletion_audit (expires_at, id);
