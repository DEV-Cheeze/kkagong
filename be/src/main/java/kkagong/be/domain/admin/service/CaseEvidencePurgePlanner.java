package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import kkagong.be.domain.admin.entity.CaseEvidenceAudit.EvidenceType;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.Decision;
import kkagong.be.domain.admin.repository.CaseEvidenceRetentionRepository;
import kkagong.be.domain.admin.service.CaseEvidencePurgeCandidates.Material;
import kkagong.be.domain.inquiry.entity.Inquiry;
import kkagong.be.domain.inquiry.repository.InquiryAttachmentRepository;
import kkagong.be.domain.inquiry.repository.InquiryRepository;
import kkagong.be.domain.report.entity.Report;
import kkagong.be.domain.report.repository.ReportRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class CaseEvidencePurgePlanner {

  private final InquiryRepository inquiries;
  private final InquiryAttachmentRepository attachments;
  private final ReportRepository reports;
  private final CaseEvidenceRetentionRepository retentions;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  public CaseIds findCasesForGuest(long guestId) {
    // 게스트 행을 잠근 상태에서 삭제로 참조가 사라지기 전에 사건 번호만 읽는다.
    return new CaseIds(inquiries.findIdsByGuestId(guestId), reports.findIdsByRelatedGuestId(guestId));
  }

  public void classifyAfterGuestDeletion(CaseIds cases) {
    // 삭제가 성공한 뒤 사건 행 잠금 아래 최신 상태를 읽고 진행 중인 사건은 건너뛴다.
    Instant now = clock.instant();
    for (Long inquiryId : cases.inquiryIds()) {
      inquiries.findByIdForUpdate(inquiryId).filter(inquiry -> inquiry.getAnsweredAt() != null)
          .ifPresent(inquiry -> classifyCompletedInquiry(inquiry,
              retentions.findInquiryRetentions(inquiry, Decision.APPROVED), now));
    }
    for (Long reportId : cases.reportIds()) {
      reports.findByIdForUpdate(reportId).filter(report -> report.getResolvedAt() != null)
          .ifPresent(report -> classifyCompletedReport(report, retentions
              .findByReport_ReportIdAndDecision(reportId, Decision.APPROVED)
              .map(CaseEvidenceRetention::getPurgeAt).orElse(null), now));
    }
  }

  public void classifyCompletedInquiry(Inquiry inquiry, List<CaseEvidenceRetention> approvals, Instant now) {
    // 승인된 원문과 첨부 가운데 기한이 남은 자료를 각각 보관 대상으로 표시한다.
    long inquiryId = inquiry.getInquiryId();
    boolean retainOriginal = false;
    var retainedAttachmentIds = new HashSet<Long>();
    for (CaseEvidenceRetention approval : approvals) {
      if (!CaseEvidenceRetention.isWithinApprovedRetention(approval.getPurgeAt(), now)) {
        continue;
      }
      if (approval.getInquiryAttachment() == null) {
        retainOriginal = true;
      } else {
        retainedAttachmentIds.add(approval.getInquiryAttachment().getAttachmentId());
      }
    }

    // 이미 파기한 원문은 제외하고, 각 첨부는 원문의 승인 여부와 무관하게 판단한다.
    var candidates = new ArrayList<Material>();
    if (inquiry.getOriginalPurgedAt() == null && !retainOriginal) {
      candidates.add(new Material(EvidenceType.INQUIRY_ORIGINAL, inquiryId, inquiryId));
    }
    for (Long attachmentId : attachments.findIdsByInquiryId(inquiryId)) {
      if (!retainedAttachmentIds.contains(attachmentId)) {
        candidates.add(new Material(EvidenceType.INQUIRY_ATTACHMENT, inquiryId, attachmentId));
      }
    }
    if (!candidates.isEmpty()) {
      events.publishEvent(new CaseEvidencePurgeCandidates(candidates));
    }
  }

  public void classifyCompletedReport(Report report, Instant approvedPurgeAt, Instant now) {
    // 신고 원문도 승인 기한 직전까지만 보관한다. 기한에 도달하면 파기 대상이다.
    if (report.getOriginalPurgedAt() == null
        && !CaseEvidenceRetention.isWithinApprovedRetention(approvedPurgeAt, now)) {
      long reportId = report.getReportId();
      events.publishEvent(new CaseEvidencePurgeCandidates(
          List.of(new Material(EvidenceType.REPORT_ORIGINAL, reportId, reportId))));
    }
  }

  public record CaseIds(List<Long> inquiryIds, List<Long> reportIds) {
  }
}
