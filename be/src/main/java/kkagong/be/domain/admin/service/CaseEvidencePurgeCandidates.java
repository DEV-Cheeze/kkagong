package kkagong.be.domain.admin.service;

import java.util.List;
import kkagong.be.domain.admin.entity.CaseEvidenceAudit.EvidenceType;

// 파기 후속 처리에 필요한 자료 종류와 번호만 전달한다.
public record CaseEvidencePurgeCandidates(List<Material> materials) {

  public CaseEvidencePurgeCandidates {
    materials = List.copyOf(materials);
  }

  public record Material(EvidenceType type, long caseId, long evidenceId) {
  }
}
