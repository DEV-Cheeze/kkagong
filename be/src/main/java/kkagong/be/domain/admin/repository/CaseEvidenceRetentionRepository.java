package kkagong.be.domain.admin.repository;

import kkagong.be.domain.admin.entity.CaseEvidenceRetention;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CaseEvidenceRetentionRepository extends JpaRepository<CaseEvidenceRetention, Long> {

  // 원문과 첨부에 등록된 제안은 자료 ID 단위로 확인한다.
  boolean existsByInquiry_InquiryId(Long inquiryId);

  boolean existsByReport_ReportId(Long reportId);

  boolean existsByInquiryAttachment_AttachmentId(Long attachmentId);
}
