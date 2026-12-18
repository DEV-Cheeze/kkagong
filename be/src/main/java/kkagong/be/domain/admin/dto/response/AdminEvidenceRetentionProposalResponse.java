package kkagong.be.domain.admin.dto.response;

import java.time.Instant;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.Decision;

public record AdminEvidenceRetentionProposalResponse(
    Long retentionId,
    Decision decision,
    Instant proposedAt
) {
}
