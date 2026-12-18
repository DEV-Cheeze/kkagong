-- S3 삭제가 시작된 파일은 승인·열람을 막고, 실패하거나 서버가 재시작되면 다시 처리한다.
ALTER TABLE inquiry_attachment ADD COLUMN purge_started_at TIMESTAMPTZ;

-- 삭제된 계정의 완료 사건만 파기 후보를 다시 조회한다.
CREATE INDEX idx_inquiry_completed_after_guest_deletion ON inquiry (id)
    WHERE guest_id IS NULL AND answered_at IS NOT NULL;
CREATE INDEX idx_report_original_pending_purge ON report (id)
    WHERE (reporter_guest_id IS NULL OR target_guest_id IS NULL)
      AND resolved_at IS NOT NULL AND original_purged_at IS NULL;
