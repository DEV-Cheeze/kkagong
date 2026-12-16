package kkagong.be.domain.admin.repository;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.Decision;
import kkagong.be.domain.inquiry.entity.Inquiry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CaseEvidenceRetentionRepository extends JpaRepository<CaseEvidenceRetention, Long> {

  String AVAILABLE_PROPOSALS = """
      FROM CaseEvidenceRetention retention
      LEFT JOIN retention.inquiry inquiry
      LEFT JOIN retention.report report
      LEFT JOIN retention.inquiryAttachment attachment
      LEFT JOIN attachment.inquiry attachmentInquiry
      WHERE retention.decision = :decision
        AND inquiry.originalPurgedAt IS NULL AND report.originalPurgedAt IS NULL
        AND attachment.purgeStartedAt IS NULL
      """;

  // 승인·반려할 수 있는 자료의 식별자만 읽고 원문과 첨부 내용은 조회하지 않는다.
  @Query(value = """
      SELECT retention.retentionId AS retentionId, retention.proposalReason AS proposalReason,
          retention.proposedAt AS proposedAt, COALESCE(inquiry.inquiryId, attachmentInquiry.inquiryId) AS inquiryId,
          report.reportId AS reportId, attachment.attachmentId AS attachmentId
      """ + AVAILABLE_PROPOSALS + """
      ORDER BY retention.proposedAt DESC, retention.retentionId DESC
      """, countQuery = "SELECT COUNT(retention)\n" + AVAILABLE_PROPOSALS)
  Page<ProposalRow> findAvailableProposals(@Param("decision") Decision decision, Pageable pageable);

  // 원문과 첨부에 등록된 제안은 자료 ID 단위로 확인한다.
  boolean existsByInquiry_InquiryId(Long inquiryId);

  boolean existsByReport_ReportId(Long reportId);

  boolean existsByInquiryAttachment_AttachmentId(Long attachmentId);

  // 제안 상태는 사건 행을 먼저 잠근 뒤 읽도록 여기서는 사건 ID만 조회한다.
  @Query(value = """
      SELECT COALESCE(retention.inquiry_id, attachment.inquiry_id) AS "inquiryId",
          retention.report_id AS "reportId"
      FROM case_evidence_retention retention
      LEFT JOIN inquiry_attachment attachment ON attachment.id = retention.inquiry_attachment_id
      WHERE retention.id = :retentionId
      """, nativeQuery = true)
  Optional<CaseReference> findCaseReferenceById(@Param("retentionId") long retentionId);

  // 승인·반려는 같은 제안 행을 잠근 뒤 최신 결정 상태를 확인한다.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT retention FROM CaseEvidenceRetention retention WHERE retention.retentionId = :retentionId")
  Optional<CaseEvidenceRetention> findByIdForUpdate(@Param("retentionId") long retentionId);

  // 승인된 문의 원문과 첨부를 읽어 완료 시 기한을 채우고 원문 열람 여부를 확인한다.
  @Query("""
      SELECT retention FROM CaseEvidenceRetention retention
      LEFT JOIN retention.inquiryAttachment attachment
      WHERE (retention.inquiry = :inquiry OR attachment.inquiry = :inquiry)
        AND retention.decision = :decision
      """)
  List<CaseEvidenceRetention> findInquiryRetentions(@Param("inquiry") Inquiry inquiry,
      @Param("decision") Decision decision);

  Optional<CaseEvidenceRetention> findByReport_ReportIdAndDecision(long reportId, Decision decision);

  Optional<CaseEvidenceRetention> findByInquiry_InquiryIdAndDecision(long inquiryId, Decision decision);

  Optional<CaseEvidenceRetention> findByInquiryAttachment_AttachmentIdAndDecision(long attachmentId, Decision decision);

  interface ProposalRow {

    long getRetentionId();

    String getProposalReason();

    Instant getProposedAt();

    Long getInquiryId();

    Long getReportId();

    Long getAttachmentId();
  }

  interface CaseReference {

    Long getInquiryId();

    Long getReportId();
  }
}
