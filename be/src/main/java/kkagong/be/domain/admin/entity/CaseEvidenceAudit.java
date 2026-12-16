package kkagong.be.domain.admin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import kkagong.be.domain.admin.enums.OperatorRole;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "case_evidence_audit")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CaseEvidenceAudit {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  // 원문과 첨부가 파기돼도 사건·대상 번호를 값으로 보존한다.
  @Enumerated(EnumType.STRING)
  @Column(name = "evidence_type", nullable = false, updatable = false, length = 24)
  private EvidenceType evidenceType;

  @Column(name = "case_id", nullable = false, updatable = false)
  private Long caseId;

  @Column(name = "evidence_id", nullable = false, updatable = false)
  private Long evidenceId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false, length = 16)
  private Action action;

  @Column(name = "actor_operator_id", updatable = false)
  private Long actorOperatorId;

  @Enumerated(EnumType.STRING)
  @Column(name = "actor_role", updatable = false, length = 16)
  private OperatorRole actorRole;

  @Column(nullable = false, updatable = false, columnDefinition = "text")
  private String reason;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  // V28에서 생성 시각을 기준으로 계산한 감사 이력의 보관 기한이다.
  @Column(name = "expires_at", insertable = false, updatable = false)
  private Instant expiresAt;

  public static CaseEvidenceAudit approved(CaseEvidenceRetention approval) {
    var attachment = approval.getInquiryAttachment();
    if (attachment != null) {
      return new CaseEvidenceAudit(EvidenceType.INQUIRY_ATTACHMENT, attachment.getInquiry().getInquiryId(),
          attachment.getAttachmentId(), approval);
    }

    var report = approval.getReport();
    if (report != null) {
      Long reportId = report.getReportId();
      return new CaseEvidenceAudit(EvidenceType.REPORT_ORIGINAL, reportId, reportId, approval);
    }

    Long inquiryId = approval.getInquiry().getInquiryId();
    return new CaseEvidenceAudit(EvidenceType.INQUIRY_ORIGINAL, inquiryId, inquiryId, approval);
  }

  private CaseEvidenceAudit(EvidenceType evidenceType, Long caseId, Long evidenceId, CaseEvidenceRetention approval) {
    // 최초 승인 당시의 처리자·사유·시각을 복사한다.
    this.evidenceType = evidenceType;
    this.caseId = caseId;
    this.evidenceId = evidenceId;
    this.action = Action.APPROVE;
    this.actorOperatorId = approval.getDecidedByOperatorId();
    this.actorRole = OperatorRole.ADMIN;
    this.reason = approval.getDecisionReason();
    this.createdAt = approval.getDecidedAt();
  }

  public static CaseEvidenceAudit purged(EvidenceType evidenceType, long caseId, long evidenceId, Instant purgedAt) {
    // 자동 파기 감사에는 자료 식별 번호와 시각만 남기고 원문, 파일명, S3 키는 기록하지 않는다.
    var audit = new CaseEvidenceAudit();
    audit.evidenceType = evidenceType;
    audit.caseId = caseId;
    audit.evidenceId = evidenceId;
    audit.action = Action.PURGE;
    audit.reason = "삭제 계정의 완료 사건 자료 보관 요건 미충족 또는 기한 만료";
    audit.createdAt = purgedAt;
    return audit;
  }

  public enum EvidenceType {
    INQUIRY_ORIGINAL,
    REPORT_ORIGINAL,
    INQUIRY_ATTACHMENT
  }

  public enum Action {
    APPROVE,
    PURGE
  }
}
