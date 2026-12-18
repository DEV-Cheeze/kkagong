-- 문의 행을 남긴 채 제목과 본문을 파기할 수 있도록 원문 파기 시각을 둔다.
ALTER TABLE inquiry
    ADD COLUMN original_purged_at TIMESTAMPTZ,
    ALTER COLUMN title DROP NOT NULL,
    ALTER COLUMN body DROP NOT NULL,
    DROP CONSTRAINT inquiry_title_not_blank,
    DROP CONSTRAINT inquiry_body_not_blank,
    DROP CONSTRAINT inquiry_answer_state;

-- 미파기 문의의 필수 입력을 유지하고, 완료 문의의 상태와 답변 시각은 계속 검증한다.
ALTER TABLE inquiry
    ADD CONSTRAINT inquiry_title_not_blank CHECK (
        original_purged_at IS NOT NULL OR (title IS NOT NULL AND title ~ '[^[:space:]]')
    ),
    ADD CONSTRAINT inquiry_body_not_blank CHECK (
        original_purged_at IS NOT NULL OR (body IS NOT NULL AND body ~ '[^[:space:]]')
    ),
    ADD CONSTRAINT inquiry_answer_state CHECK (
        (status = 'ANSWERED' AND answered_at IS NOT NULL AND (
            original_purged_at IS NOT NULL OR (public_answer IS NOT NULL AND public_answer ~ '[^[:space:]]')
        ))
        OR (status <> 'ANSWERED' AND answered_at IS NULL)
    ),
    ADD CONSTRAINT inquiry_original_purge_state CHECK (
        original_purged_at IS NULL OR (
            status = 'ANSWERED' AND answered_at IS NOT NULL
            AND isfinite(original_purged_at) AND original_purged_at >= answered_at
            AND title IS NULL AND body IS NULL
        )
    );

-- 신고 원문과 사건 당시 식별정보를 비워도 신고 번호, 처리 결과와 완료 시각을 남긴다.
ALTER TABLE report
    ADD COLUMN original_purged_at TIMESTAMPTZ,
    ALTER COLUMN target_nickname DROP NOT NULL,
    DROP CONSTRAINT report_other_description_required;

-- 원문 파기 상태에만 닉네임과 기타 신고 설명의 필수 조건을 완화한다.
ALTER TABLE report
    ADD CONSTRAINT report_other_description_required CHECK (
        original_purged_at IS NOT NULL OR type <> 'OTHER'
        OR (description IS NOT NULL AND description ~ '[^[:space:]]')
    ),
    ADD CONSTRAINT report_target_nickname_required CHECK (
        original_purged_at IS NOT NULL OR target_nickname IS NOT NULL
    ),
    ADD CONSTRAINT report_original_purge_state CHECK (
        original_purged_at IS NULL OR (
            status = 'RESOLVED' AND resolved_at IS NOT NULL
            AND isfinite(original_purged_at) AND original_purged_at >= resolved_at
            AND description IS NULL AND room_id IS NULL AND target_nickname IS NULL AND public_task_title IS NULL
        )
    );

-- 사건·자료·운영자 번호를 값으로 저장해 원문이나 첨부가 삭제된 뒤에도 감사 이력을 유지한다.
CREATE TABLE case_evidence_audit (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    evidence_type VARCHAR(24) NOT NULL,
    case_id BIGINT NOT NULL,
    evidence_id BIGINT NOT NULL,
    action VARCHAR(16) NOT NULL,
    actor_operator_id BIGINT,
    actor_role VARCHAR(16),
    reason TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    -- 각 처리 시각부터 UTC 기준 1년을 계산해 서버의 세션 시간대와 무관한 기한을 기록한다.
    expires_at TIMESTAMPTZ GENERATED ALWAYS AS (
        ((created_at AT TIME ZONE 'UTC') + INTERVAL '1 year') AT TIME ZONE 'UTC'
    ) STORED,
    CONSTRAINT case_evidence_audit_target CHECK (
        evidence_type = 'INQUIRY_ATTACHMENT'
        OR (evidence_type IN ('INQUIRY_ORIGINAL', 'REPORT_ORIGINAL') AND case_id = evidence_id)
    ),
    CONSTRAINT case_evidence_audit_action CHECK (action IN ('APPROVE', 'PURGE')),
    -- 승인자는 관리자다. 자동 파기 기록은 운영자 정보 없이 저장할 수 있다.
    CONSTRAINT case_evidence_audit_actor CHECK (
        (actor_operator_id IS NOT NULL AND actor_role IS NOT NULL AND actor_role IN ('ADMIN', 'MANAGER')
            AND (action = 'PURGE' OR actor_role = 'ADMIN'))
        OR (action = 'PURGE' AND actor_operator_id IS NULL AND actor_role IS NULL)
    ),
    CONSTRAINT case_evidence_audit_reason CHECK (reason ~ '[^[:space:]]' AND isfinite(created_at)),
    CONSTRAINT case_evidence_audit_action_once UNIQUE (evidence_type, evidence_id, action)
);

-- 기존 승인 중 보관 기간이 남은 기록을 원래 처리 시각으로 옮긴다.
INSERT INTO case_evidence_audit (
    evidence_type, case_id, evidence_id, action, actor_operator_id, actor_role, reason, created_at
)
SELECT CASE
           WHEN retention.inquiry_id IS NOT NULL THEN 'INQUIRY_ORIGINAL'
           WHEN retention.report_id IS NOT NULL THEN 'REPORT_ORIGINAL'
           ELSE 'INQUIRY_ATTACHMENT'
       END,
       COALESCE(retention.inquiry_id, retention.report_id, attachment.inquiry_id),
       COALESCE(retention.inquiry_id, retention.report_id, retention.inquiry_attachment_id),
       'APPROVE', retention.decided_by_operator_id, 'ADMIN', retention.decision_reason, retention.decided_at
FROM case_evidence_retention retention
LEFT JOIN inquiry_attachment attachment ON attachment.id = retention.inquiry_attachment_id
WHERE retention.decision = 'APPROVED'
    AND (((retention.decided_at AT TIME ZONE 'UTC') + INTERVAL '1 year') AT TIME ZONE 'UTC') > CURRENT_TIMESTAMP;

-- 원문·첨부와 별도의 감사 이력 만료 대상을 기한순으로 조회한다.
CREATE INDEX idx_case_evidence_audit_expires_at ON case_evidence_audit (expires_at);
