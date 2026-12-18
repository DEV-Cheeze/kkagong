package kkagong.be.domain.admin.dto.response;

import java.time.Instant;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.Decision;

public record AdminEvidenceRetentionDecisionResponse(
    Long retentionId,
    Decision decision,
    Long decidedByOperatorId,
    String decisionReason,
    Instant decidedAt,
    Instant purgeAt
) {
}
