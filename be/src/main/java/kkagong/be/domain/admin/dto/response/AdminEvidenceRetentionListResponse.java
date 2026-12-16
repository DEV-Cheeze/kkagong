package kkagong.be.domain.admin.dto.response;

import java.time.Instant;
import java.util.List;
import kkagong.be.domain.admin.entity.CaseEvidenceAudit.EvidenceType;

public record AdminEvidenceRetentionListResponse(
    List<Proposal> proposals,
    int page,
    int size,
    long totalElements,
    int totalPages
) {

  public record Proposal(long retentionId, Target target, String proposalReason, Instant proposedAt) {
  }

  public record Target(EvidenceType evidenceType, long caseId, long evidenceId) {
  }
}
