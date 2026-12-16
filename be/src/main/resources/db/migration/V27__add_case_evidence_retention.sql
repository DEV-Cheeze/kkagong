CREATE TABLE case_evidence_retention (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- 원문과 첨부 파일마다 보관 여부를 독립적으로 결정한다.
    inquiry_id BIGINT UNIQUE REFERENCES inquiry(id) ON DELETE CASCADE,
    report_id BIGINT UNIQUE REFERENCES report(id) ON DELETE CASCADE,
    inquiry_attachment_id BIGINT UNIQUE REFERENCES inquiry_attachment(id) ON DELETE CASCADE,

    -- 운영 계정이 삭제돼도 자료를 제안하고 결정한 운영자의 식별자는 값으로 유지한다.
    proposed_by_operator_id BIGINT NOT NULL,
    proposal_reason TEXT NOT NULL,
    proposed_at TIMESTAMPTZ NOT NULL,
    decision VARCHAR(16) NOT NULL DEFAULT 'PROPOSED',
    decided_by_operator_id BIGINT,
    decision_reason TEXT,
    decided_at TIMESTAMPTZ,

    -- 진행 중인 사건은 승인해도 종결 시각이 확정될 때까지 파기 기한이 비어 있다.
    purge_at TIMESTAMPTZ,
    version INTEGER NOT NULL DEFAULT 0,

    CONSTRAINT case_evidence_retention_one_target CHECK (
        num_nonnulls(inquiry_id, report_id, inquiry_attachment_id) = 1
    ),
    CONSTRAINT case_evidence_retention_proposal CHECK (
        proposal_reason ~ '[^[:space:]]' AND isfinite(proposed_at)
    ),
    -- 제안 상태와 최종 결정을 구분하고, 승인·반려 시 운영자·사유·시각을 함께 요구한다.
    CONSTRAINT case_evidence_retention_decision CHECK (
        (decision = 'PROPOSED' AND decided_by_operator_id IS NULL
            AND decision_reason IS NULL AND decided_at IS NULL)
        OR (decision IN ('APPROVED', 'REJECTED') AND decided_by_operator_id IS NOT NULL
            AND decision_reason IS NOT NULL AND decision_reason ~ '[^[:space:]]'
            AND decided_at IS NOT NULL AND isfinite(decided_at) AND decided_at >= proposed_at)
    ),
    CONSTRAINT case_evidence_retention_purge_at CHECK (
        purge_at IS NULL OR (decision = 'APPROVED' AND isfinite(purge_at) AND purge_at > decided_at)
    )
);

-- 종결 시각이 정해져 파기 기한을 갖는 자료만 만료 조회 인덱스에 포함한다.
CREATE INDEX idx_case_evidence_retention_purge_at ON case_evidence_retention (purge_at)
    WHERE purge_at IS NOT NULL;
