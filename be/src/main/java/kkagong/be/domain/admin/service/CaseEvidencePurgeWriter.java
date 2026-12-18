package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import kkagong.be.domain.admin.entity.CaseEvidenceAudit;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.Decision;
import kkagong.be.domain.admin.repository.CaseEvidenceAuditRepository;
import kkagong.be.domain.admin.repository.CaseEvidencePurgeRepository;
import kkagong.be.domain.admin.repository.CaseEvidenceRetentionRepository;
import kkagong.be.domain.admin.service.CaseEvidencePurgeCandidates.Material;
import kkagong.be.domain.inquiry.repository.InquiryAttachmentRepository;
import kkagong.be.domain.inquiry.repository.InquiryRepository;
import kkagong.be.domain.report.repository.ReportRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED)
public class CaseEvidencePurgeWriter {

  private final InquiryRepository inquiries;
  private final ReportRepository reports;
  private final InquiryAttachmentRepository attachments;
  private final CaseEvidenceRetentionRepository retentions;
  private final CaseEvidencePurgeRepository purgeRepository;
  private final CaseEvidenceAuditRepository audits;
  private final Clock clock;

  public void purgeInquiryOriginal(Material material) {
    // 보관 승인과 같은 문의 행을 잠근 뒤 후보를 수집한 시점 이후의 변경을 다시 확인한다.
    long inquiryId = material.caseId();
    var inquiry = inquiries.findByIdForUpdate(inquiryId).orElse(null);
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    if (inquiry == null || inquiry.getGuest() != null || inquiry.getOriginalPurgedAt() != null
        || !isCompletedAt(inquiry.getAnsweredAt(), now)
        || isRetained(retentions.findByInquiry_InquiryIdAndDecision(inquiryId, Decision.APPROVED), now)) {
      return;
    }

    // 원문 파기와 감사 이력을 함께 커밋한다. 감사 저장이 실패하면 원문 파기도 롤백된다.
    purgeRepository.clearInquiryOriginal(inquiryId, now);
    recordPurge(material, now);
  }

  public void purgeReportOriginal(Material material) {
    // 신고자의 계정이나 대상 계정이 삭제된 완료 신고에만 자료별 파기 기준을 적용한다.
    long reportId = material.caseId();
    var report = reports.findByIdForUpdate(reportId).orElse(null);
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    if (report == null || (report.getReporter() != null && report.getTarget() != null)
        || report.getOriginalPurgedAt() != null || !isCompletedAt(report.getResolvedAt(), now)
        || isRetained(retentions.findByReport_ReportIdAndDecision(reportId, Decision.APPROVED), now)) {
      return;
    }

    purgeRepository.clearReportOriginal(reportId, now);
    recordPurge(material, now);
  }

  public Optional<String> startAttachmentPurge(Material material) {
    // 문의 행 잠금 아래 첨부별 승인을 확인하고, S3 호출 전 파기 시작을 커밋한다.
    var inquiry = inquiries.findByIdForUpdate(material.caseId()).orElse(null);
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    if (inquiry == null || inquiry.getGuest() != null || !isCompletedAt(inquiry.getAnsweredAt(), now)) {
      return Optional.empty();
    }
    return attachments.findByInquiry_InquiryIdAndAttachmentId(material.caseId(), material.evidenceId())
        .filter(attachment -> attachment.getPurgeStartedAt() != null || !isRetained(
            retentions.findByInquiryAttachment_AttachmentIdAndDecision(material.evidenceId(), Decision.APPROVED), now))
        .map(attachment -> {
          attachment.startPurge(now);
          return attachment.getObjectKey();
        });
  }

  public void finishAttachmentPurge(Material material) {
    // S3 삭제 성공 후 문의를 다시 잠가 같은 첨부와 감사가 한 번만 DB에 반영되게 한다.
    if (inquiries.findByIdForUpdate(material.caseId()).isEmpty()) {
      return;
    }
    attachments.findByInquiry_InquiryIdAndAttachmentId(material.caseId(), material.evidenceId())
        .filter(attachment -> attachment.getPurgeStartedAt() != null)
        .ifPresent(attachment -> {
          attachments.delete(attachment);
          recordPurge(material, clock.instant());
        });
  }

  private void recordPurge(Material material, Instant now) {
    audits.save(CaseEvidenceAudit.purged(material.type(), material.caseId(), material.evidenceId(), now));
  }

  private static boolean isCompletedAt(Instant completedAt, Instant now) {
    return completedAt != null && !completedAt.isAfter(now);
  }

  private static boolean isRetained(Optional<CaseEvidenceRetention> approval, Instant now) {
    return CaseEvidenceRetention.isWithinApprovedRetention(approval.map(CaseEvidenceRetention::getPurgeAt).orElse(null),
        now);
  }
}
