package kkagong.be.domain.admin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "inquiry_reassignment_audit")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InquiryReassignmentAudit {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "inquiry_id", nullable = false, updatable = false)
  private Long inquiryId;

  @Column(name = "actor_operator_id", nullable = false, updatable = false)
  private Long actorOperatorId;

  // 이전 운영 계정이 삭제된 문의는 재배정 직전 담당자 ID가 비어 있을 수 있다.
  @Column(name = "previous_assignee_operator_id", updatable = false)
  private Long previousAssigneeOperatorId;

  @Column(name = "new_assignee_operator_id", nullable = false, updatable = false)
  private Long newAssigneeOperatorId;

  @Column(name = "reason", nullable = false, updatable = false, columnDefinition = "text")
  private String reason;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  public InquiryReassignmentAudit(Long inquiryId, Long actorOperatorId, Long previousAssigneeOperatorId,
      Long newAssigneeOperatorId, String reason, Instant createdAt) {
    this.inquiryId = inquiryId;
    this.actorOperatorId = actorOperatorId;
    this.previousAssigneeOperatorId = previousAssigneeOperatorId;
    this.newAssigneeOperatorId = newAssigneeOperatorId;
    this.reason = reason;
    this.createdAt = createdAt;
  }
}
