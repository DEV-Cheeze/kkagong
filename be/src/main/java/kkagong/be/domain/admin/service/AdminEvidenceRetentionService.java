package kkagong.be.domain.admin.service;

import java.time.Clock;
import kkagong.be.domain.admin.dto.response.AdminEvidenceRetentionProposalResponse;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.CaseEvidenceRetentionBuilder;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.CaseEvidenceRetentionRepository;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.inquiry.entity.Inquiry;
import kkagong.be.domain.inquiry.repository.InquiryAttachmentRepository;
import kkagong.be.domain.inquiry.repository.InquiryRepository;
import kkagong.be.domain.report.repository.ReportRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED)
public class AdminEvidenceRetentionService {

  private final InquiryRepository inquiries;
  private final InquiryAttachmentRepository attachments;
  private final ReportRepository reports;
  private final OperatorAccountRepository operatorAccounts;
  private final CaseEvidenceRetentionRepository retentions;
  private final Clock clock;

  public AdminEvidenceRetentionProposalResponse proposeInquiry(long inquiryId, long operatorId, long sessionVersion,
      String reason) {
    // 문의를 잠근 상태에서 담당자를 확인하고 원문 한 건을 제안한다.
    var inquiry = lockAssignedInquiry(inquiryId, operatorId, sessionVersion);
    var proposal = proposalBy(operatorId, reason).inquiry(inquiry).build();
    return saveProposal(proposal, retentions.existsByInquiry_InquiryId(inquiryId));
  }

  public AdminEvidenceRetentionProposalResponse proposeAttachment(long inquiryId, long attachmentId, long operatorId,
      long sessionVersion, String reason) {
    lockAssignedInquiry(inquiryId, operatorId, sessionVersion);
    // 첨부 ID와 문의 ID가 함께 일치하는 파일을 선택해 파일별로 제안한다.
    var attachment = attachments.findByInquiry_InquiryIdAndAttachmentId(inquiryId, attachmentId)
        .orElseThrow(() -> new ErrorException(ErrorCode.INQUIRY_ATTACHMENT_NOT_FOUND));
    var proposal = proposalBy(operatorId, reason).inquiryAttachment(attachment).build();
    return saveProposal(proposal, retentions.existsByInquiryAttachment_AttachmentId(attachmentId));
  }

  public AdminEvidenceRetentionProposalResponse proposeReport(long reportId, long operatorId, long sessionVersion,
      String reason) {
    requireCurrentManager(operatorId, sessionVersion);
    // 기존 배정과 결과 확정에서 쓰는 신고 행 잠금을 공유해 최신 담당자를 확인한다.
    var report = reports.findByIdForUpdate(reportId)
        .orElseThrow(() -> new ErrorException(ErrorCode.REPORT_NOT_FOUND));
    requireAssignee(report.getAssignee(), operatorId);
    var proposal = proposalBy(operatorId, reason).report(report).build();
    return saveProposal(proposal, retentions.existsByReport_ReportId(reportId));
  }

  private Inquiry lockAssignedInquiry(long inquiryId, long operatorId, long sessionVersion) {
    requireCurrentManager(operatorId, sessionVersion);
    // 문의 재배정과 같은 행 잠금을 확보한 뒤 현재 담당자를 판정한다.
    var inquiry = inquiries.findByIdForUpdate(inquiryId)
        .orElseThrow(() -> new ErrorException(ErrorCode.INQUIRY_NOT_FOUND));
    requireAssignee(inquiry.getAssignee(), operatorId);
    return inquiry;
  }

  private void requireCurrentManager(long operatorId, long sessionVersion) {
    // 제안이 커밋될 때까지 운영 계정의 활성 상태와 세션 버전을 보호한다.
    var operator = operatorAccounts.findEnabledByIdForShare(operatorId)
        .filter(account -> account.getSessionVersion() == sessionVersion)
        .orElseThrow(() -> new ErrorException(ErrorCode.UNAUTHORIZED));
    if (operator.getRole() != OperatorRole.MANAGER) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
  }

  private void requireAssignee(OperatorAccount assignee, long operatorId) {
    if (assignee == null || !assignee.getOperatorId().equals(operatorId)) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
  }

  private CaseEvidenceRetentionBuilder proposalBy(long operatorId, String reason) {
    // 제안자와 시각은 인증된 운영 세션과 서버 시계에서 가져온다.
    return CaseEvidenceRetention.builder()
        .proposedByOperatorId(operatorId)
        .proposalReason(reason)
        .proposedAt(clock.instant());
  }

  private AdminEvidenceRetentionProposalResponse saveProposal(CaseEvidenceRetention proposal, boolean exists) {
    // 같은 사건 행 잠금에서 중복을 판정해 기존 제안이나 보관 결정을 보존한다.
    if (exists) {
      throw new ErrorException(ErrorCode.CASE_EVIDENCE_RETENTION_PROPOSAL_EXISTS);
    }
    var saved = retentions.save(proposal);
    return new AdminEvidenceRetentionProposalResponse(saved.getRetentionId(), saved.getDecision(),
        saved.getProposedAt());
  }
}
