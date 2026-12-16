package kkagong.be.domain.admin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.inquiry.entity.Inquiry;
import kkagong.be.domain.inquiry.entity.InquiryAttachment;
import kkagong.be.domain.report.entity.Report;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "case_evidence_retention")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CaseEvidenceRetention {

  private static final long RETENTION_DAYS = 90;

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long retentionId;

  // 한 행은 문의 원문, 신고 원문, 문의 첨부 파일 중 하나만 가리킨다.
  @OneToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "inquiry_id", unique = true, updatable = false)
  private Inquiry inquiry;

  @OneToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "report_id", unique = true, updatable = false)
  private Report report;

  @OneToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "inquiry_attachment_id", unique = true, updatable = false)
  private InquiryAttachment inquiryAttachment;

  // 제안·결정 당시의 운영자 ID를 저장해 운영 계정 삭제 뒤에도 결정자를 식별한다.
  @Column(name = "proposed_by_operator_id", nullable = false, updatable = false)
  private Long proposedByOperatorId;

  @Column(name = "proposal_reason", nullable = false, updatable = false, columnDefinition = "text")
  private String proposalReason;

  @Column(name = "proposed_at", nullable = false, updatable = false)
  private Instant proposedAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "decision", nullable = false, length = 16)
  private Decision decision;

  @Column(name = "decided_by_operator_id")
  private Long decidedByOperatorId;

  @Column(name = "decision_reason", columnDefinition = "text")
  private String decisionReason;

  @Column(name = "decided_at")
  private Instant decidedAt;

  @Column(name = "purge_at")
  private Instant purgeAt;

  // 승인과 반려가 겹치면 먼저 저장된 결정을 보호한다.
  @Version
  @Column(name = "version", nullable = false)
  private int version;

  @Builder
  private CaseEvidenceRetention(Inquiry inquiry, Report report, InquiryAttachment inquiryAttachment,
      Long proposedByOperatorId, String proposalReason, Instant proposedAt) {
    // 원문과 파일을 각각 제안하도록 대상 하나와 제안 사유를 확인한다.
    int targetCount = (inquiry == null ? 0 : 1) + (report == null ? 0 : 1)
        + (inquiryAttachment == null ? 0 : 1);
    if (targetCount != 1) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    this.inquiry = inquiry;
    this.report = report;
    this.inquiryAttachment = inquiryAttachment;
    this.proposedByOperatorId = Objects.requireNonNull(proposedByOperatorId);
    this.proposalReason = requireReason(proposalReason);
    this.proposedAt = Objects.requireNonNull(proposedAt).truncatedTo(ChronoUnit.MICROS);
    this.decision = Decision.PROPOSED;
  }

  public boolean decide(OperatorAccount administrator, boolean retain, String reason, Instant decidedAt) {
    // 관리자가 최초 결정의 사유와 시각을 남긴다. 이미 결정된 자료는 기존 결과를 유지한다.
    if (administrator.getRole() != OperatorRole.ADMIN || !administrator.isEnabled()) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
    if (decision != Decision.PROPOSED) {
      return false;
    }

    Long operatorId = Objects.requireNonNull(administrator.getOperatorId());
    String normalizedReason = requireReason(reason);
    Instant decisionTime = Objects.requireNonNull(decidedAt).truncatedTo(ChronoUnit.MICROS);
    if (decisionTime.isBefore(proposedAt)) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    Instant deadline = retain ? calculatePurgeDeadline(decisionTime) : null;

    // 이미 종결된 사건은 기존 완료 시각을 사용한다. 반려된 자료에는 기한을 부여하지 않는다.
    this.decision = retain ? Decision.APPROVED : Decision.REJECTED;
    this.decidedByOperatorId = operatorId;
    this.decisionReason = normalizedReason;
    this.decidedAt = decisionTime;
    this.purgeAt = deadline;
    return true;
  }

  public void recordPurgeDeadlineAfterCompletion() {
    // 진행 중 승인한 자료는 사건을 종결할 때 확정된 완료 시각으로 기한을 채운다.
    if (decision == Decision.APPROVED && purgeAt == null) {
      purgeAt = calculatePurgeDeadline(decidedAt);
    }
  }

  public static boolean allowsReadAt(boolean accountDeleted, Instant completedAt, Instant approvedPurgeAt, Instant now) {
    // 계정이 삭제된 완료 사건은 자료별 승인 기한 직전까지만 열람할 수 있다.
    return !accountDeleted || completedAt == null || isWithinApprovedRetention(approvedPurgeAt, now);
  }

  public static boolean isWithinApprovedRetention(Instant approvedPurgeAt, Instant now) {
    return approvedPurgeAt != null && now.isBefore(approvedPurgeAt);
  }

  private Instant calculatePurgeDeadline(Instant approvalTime) {
    Instant completedAt;
    if (report != null) {
      completedAt = report.getResolvedAt();
    } else {
      // 파일의 기한은 그 파일이 속한 문의의 답변 완료 시각을 기준으로 삼는다.
      Inquiry source = inquiry != null ? inquiry : inquiryAttachment.getInquiry();
      completedAt = source.getAnsweredAt();
    }
    if (completedAt == null) {
      return null;
    }
    Instant deadline = completedAt.truncatedTo(ChronoUnit.MICROS).plus(RETENTION_DAYS, ChronoUnit.DAYS);
    // 이미 보관 기한에 도달한 자료는 승인할 수 없다.
    if (!deadline.isAfter(approvalTime)) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    return deadline;
  }

  private static String requireReason(String reason) {
    if (reason == null || reason.isBlank()) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    return reason.strip();
  }

  public enum Decision {
    PROPOSED,
    APPROVED,
    REJECTED
  }
}
