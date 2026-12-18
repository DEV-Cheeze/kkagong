package kkagong.be.domain.admin.service;

import java.time.Clock;
import kkagong.be.domain.admin.dto.response.AdminEvidenceRetentionDecisionResponse;
import kkagong.be.domain.admin.dto.response.AdminEvidenceRetentionListResponse;
import kkagong.be.domain.admin.dto.response.AdminEvidenceRetentionListResponse.Proposal;
import kkagong.be.domain.admin.dto.response.AdminEvidenceRetentionListResponse.Target;
import kkagong.be.domain.admin.dto.response.AdminEvidenceRetentionProposalResponse;
import kkagong.be.domain.admin.entity.CaseEvidenceAudit;
import kkagong.be.domain.admin.entity.CaseEvidenceAudit.EvidenceType;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.CaseEvidenceRetentionBuilder;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.Decision;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.CaseEvidenceAuditRepository;
import kkagong.be.domain.admin.repository.CaseEvidenceRetentionRepository;
import kkagong.be.domain.admin.repository.CaseEvidenceRetentionRepository.CaseReference;
import kkagong.be.domain.admin.repository.CaseEvidenceRetentionRepository.ProposalRow;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.inquiry.entity.Inquiry;
import kkagong.be.domain.inquiry.repository.InquiryAttachmentRepository;
import kkagong.be.domain.inquiry.repository.InquiryRepository;
import kkagong.be.domain.report.repository.ReportRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED)
public class AdminEvidenceRetentionService {

  private static final int MAX_PAGE_SIZE = 100;

  private final InquiryRepository inquiries;
  private final InquiryAttachmentRepository attachments;
  private final ReportRepository reports;
  private final OperatorAccountRepository operatorAccounts;
  private final CaseEvidenceRetentionRepository retentions;
  private final CaseEvidenceAuditRepository evidenceAudits;
  private final Clock clock;

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public AdminEvidenceRetentionListResponse getPendingProposals(OperatorRole role, int page, int size) {
    if (role != OperatorRole.ADMIN) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
    if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (long) page * size > Integer.MAX_VALUE) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 같은 스냅샷에서 대기 목록과 전체 건수를 읽는다.
    var result = retentions.findAvailableProposals(Decision.PROPOSED, PageRequest.of(page, size))
        .map(row -> new Proposal(row.getRetentionId(), proposalTarget(row), row.getProposalReason(), row.getProposedAt()));
    return new AdminEvidenceRetentionListResponse(result.getContent(), result.getNumber(), result.getSize(),
        result.getTotalElements(), result.getTotalPages());
  }

  private Target proposalTarget(ProposalRow row) {
    if (row.getAttachmentId() != null) {
      return new Target(EvidenceType.INQUIRY_ATTACHMENT, row.getInquiryId(), row.getAttachmentId());
    }
    if (row.getReportId() != null) {
      return new Target(EvidenceType.REPORT_ORIGINAL, row.getReportId(), row.getReportId());
    }
    return new Target(EvidenceType.INQUIRY_ORIGINAL, row.getInquiryId(), row.getInquiryId());
  }

  public AdminEvidenceRetentionProposalResponse proposeInquiry(long inquiryId, long operatorId, long sessionVersion,
      String reason) {
    // 문의를 잠근 상태에서 담당자를 확인하고 원문 한 건을 제안한다.
    var inquiry = lockAssignedInquiry(inquiryId, operatorId, sessionVersion);
    requireUnpurgedOriginal(inquiry.getOriginalPurgedAt() == null);
    var proposal = proposalBy(operatorId, reason).inquiry(inquiry).build();
    return saveProposal(proposal, retentions.existsByInquiry_InquiryId(inquiryId));
  }

  public AdminEvidenceRetentionProposalResponse proposeAttachment(long inquiryId, long attachmentId, long operatorId,
      long sessionVersion, String reason) {
    lockAssignedInquiry(inquiryId, operatorId, sessionVersion);
    // 첨부 ID와 문의 ID가 함께 일치하는 파일을 선택해 파일별로 제안한다.
    var attachment = attachments.findByInquiry_InquiryIdAndAttachmentId(inquiryId, attachmentId)
        .filter(file -> file.getPurgeStartedAt() == null)
        .orElseThrow(() -> new ErrorException(ErrorCode.INQUIRY_ATTACHMENT_NOT_FOUND));
    var proposal = proposalBy(operatorId, reason).inquiryAttachment(attachment).build();
    return saveProposal(proposal, retentions.existsByInquiryAttachment_AttachmentId(attachmentId));
  }

  public AdminEvidenceRetentionProposalResponse proposeReport(long reportId, long operatorId, long sessionVersion,
      String reason) {
    requireCurrentOperator(operatorId, sessionVersion, OperatorRole.MANAGER);
    // 기존 배정과 결과 확정에서 쓰는 신고 행 잠금을 공유해 최신 담당자를 확인한다.
    var report = reports.findByIdForUpdate(reportId)
        .orElseThrow(() -> new ErrorException(ErrorCode.REPORT_NOT_FOUND));
    requireAssignee(report.getAssignee(), operatorId);
    requireUnpurgedOriginal(report.getOriginalPurgedAt() == null);
    var proposal = proposalBy(operatorId, reason).report(report).build();
    return saveProposal(proposal, retentions.existsByReport_ReportId(reportId));
  }

  public AdminEvidenceRetentionDecisionResponse decideProposal(long retentionId, long operatorId, long sessionVersion,
      Decision decision, String reason) {
    var administrator = requireCurrentOperator(operatorId, sessionVersion, OperatorRole.ADMIN);
    if (decision != Decision.APPROVED && decision != Decision.REJECTED) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 사건을 먼저 잠가 답변·신고 확정과 같은 순서로 제안 행에 접근한다.
    var source = retentions.findCaseReferenceById(retentionId)
        .orElseThrow(() -> new ErrorException(ErrorCode.CASE_EVIDENCE_RETENTION_NOT_FOUND));
    lockCase(source);
    var proposal = retentions.findByIdForUpdate(retentionId)
        .orElseThrow(() -> new ErrorException(ErrorCode.CASE_EVIDENCE_RETENTION_NOT_FOUND));

    // 파기 처리와 같은 사건 락 안에서 원문과 파일을 다시 확인해 파기 중인 자료의 재승인을 막는다.
    requireAvailableEvidence(proposal);

    // 제안 행이 잠긴 뒤 최초 결정만 저장하고, 기한은 기존 사건 완료 시각으로 계산한다.
    if (!proposal.decide(administrator, decision == Decision.APPROVED, reason, clock.instant())) {
      throw new ErrorException(ErrorCode.CASE_EVIDENCE_RETENTION_ALREADY_DECIDED);
    }
    if (decision == Decision.APPROVED) {
      // 원문이나 첨부를 파기해도 남을 승인 이력을 결정과 같은 트랜잭션에 저장한다.
      evidenceAudits.save(CaseEvidenceAudit.approved(proposal));
    }
    return new AdminEvidenceRetentionDecisionResponse(proposal.getRetentionId(), proposal.getDecision(),
        proposal.getDecidedByOperatorId(), proposal.getDecisionReason(), proposal.getDecidedAt(), proposal.getPurgeAt());
  }

  private void lockCase(CaseReference source) {
    // 첨부 제안도 소속 문의 행을 잠가 같은 문의의 답변 완료와 조율한다.
    Long inquiryId = source.getInquiryId();
    boolean locked = inquiryId != null ? inquiries.findByIdForUpdate(inquiryId).isPresent()
        : reports.findByIdForUpdate(source.getReportId()).isPresent();
    if (!locked) {
      throw new ErrorException(ErrorCode.CASE_EVIDENCE_RETENTION_NOT_FOUND);
    }
  }

  private Inquiry lockAssignedInquiry(long inquiryId, long operatorId, long sessionVersion) {
    requireCurrentOperator(operatorId, sessionVersion, OperatorRole.MANAGER);
    // 문의 재배정과 같은 행 잠금을 확보한 뒤 현재 담당자를 판정한다.
    var inquiry = inquiries.findByIdForUpdate(inquiryId)
        .orElseThrow(() -> new ErrorException(ErrorCode.INQUIRY_NOT_FOUND));
    requireAssignee(inquiry.getAssignee(), operatorId);
    return inquiry;
  }

  private OperatorAccount requireCurrentOperator(long operatorId, long sessionVersion, OperatorRole requiredRole) {
    // 제안과 결정이 커밋될 때까지 운영 계정의 활성 상태와 세션 버전을 보호한다.
    var operator = operatorAccounts.findEnabledByIdForShare(operatorId)
        .filter(account -> account.getSessionVersion() == sessionVersion)
        .orElseThrow(() -> new ErrorException(ErrorCode.UNAUTHORIZED));
    if (operator.getRole() != requiredRole) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
    return operator;
  }

  private void requireAssignee(OperatorAccount assignee, long operatorId) {
    if (assignee == null || !assignee.getOperatorId().equals(operatorId)) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
  }

  private void requireAvailableEvidence(CaseEvidenceRetention proposal) {
    if (proposal.getInquiry() != null) {
      requireUnpurgedOriginal(proposal.getInquiry().getOriginalPurgedAt() == null);
    } else if (proposal.getReport() != null) {
      requireUnpurgedOriginal(proposal.getReport().getOriginalPurgedAt() == null);
    } else if (proposal.getInquiryAttachment().getPurgeStartedAt() != null) {
      throw new ErrorException(ErrorCode.CASE_EVIDENCE_RETENTION_NOT_FOUND);
    }
  }

  private void requireUnpurgedOriginal(boolean originalAvailable) {
    if (!originalAvailable) {
      throw new ErrorException(ErrorCode.CASE_EVIDENCE_RETENTION_NOT_FOUND);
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
