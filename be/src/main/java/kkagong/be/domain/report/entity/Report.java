package kkagong.be.domain.report.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.report.enums.ReportResultType;
import kkagong.be.domain.report.enums.ReportStatus;
import kkagong.be.domain.report.enums.ReportType;
import kkagong.be.global.entity.BaseEntity;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "report")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Report extends BaseEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long reportId;

  // 게스트가 삭제되면 DB에서 참조를 해제하고 사건 정보는 보존한다.
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "reporter_guest_id", updatable = false)
  private Guest reporter;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "target_guest_id", updatable = false)
  private Guest target;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "assignee_operator_id")
  private OperatorAccount assignee;

  @Enumerated(EnumType.STRING)
  @Column(name = "type", nullable = false, updatable = false, length = 32)
  private ReportType type;

  @Column(name = "description", updatable = false, columnDefinition = "text")
  private String description;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 16)
  private ReportStatus status;

  // 이후 닉네임이나 공개 작업명이 바뀌어도 사건 당시의 값을 조회할 수 있게 별도로 보관한다.
  @Column(name = "occurred_at", nullable = false, updatable = false)
  private Instant occurredAt;

  @Column(name = "room_id", updatable = false)
  private Long roomId;

  @Column(name = "target_nickname", updatable = false, columnDefinition = "text")
  private String targetNickname;

  @Column(name = "public_task_title", updatable = false, columnDefinition = "text")
  private String publicTaskTitle;

  // 완료된 신고에서 원문과 사건 당시 식별정보를 파기한 시점을 표시한다.
  @Column(name = "original_purged_at")
  private Instant originalPurgedAt;

  // 운영자 판단과 신고자에게 전달할 결과 문구를 각각 보관한다.
  @Column(name = "internal_review", columnDefinition = "text")
  private String internalReview;

  @Column(name = "public_result", columnDefinition = "text")
  private String publicResult;

  @Enumerated(EnumType.STRING)
  @Column(name = "result_type", length = 16)
  private ReportResultType resultType;

  @Column(name = "assigned_at")
  private Instant assignedAt;

  @Column(name = "resolved_at")
  private Instant resolvedAt;

  @Builder
  public Report(Guest reporter, Guest target, ReportType type, String description, Instant occurredAt,
      Long roomId, String targetNickname, String publicTaskTitle) {
    // 신고 유형 한 가지를 받고 기타 유형의 설명 누락과 공백 입력을 거부한다.
    if (type == null || (type == ReportType.OTHER && (description == null || description.isBlank()))) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    this.reporter = Objects.requireNonNull(reporter);
    this.target = Objects.requireNonNull(target);
    this.type = type;
    this.description = description;
    this.status = ReportStatus.RECEIVED;
    this.occurredAt = Objects.requireNonNull(occurredAt);
    this.roomId = roomId;
    this.targetNickname = Objects.requireNonNull(targetNickname);
    this.publicTaskTitle = publicTaskTitle;
  }

  public void assignTo(OperatorAccount operator, Instant assignedAt) {
    // 현재 담당자가 다시 요청하면 저장된 배정 시각과 상태를 유지한다.
    if (isAssignedTo(operator)) {
      return;
    }

    // 접수 상태인 신고만 처음 배정할 수 있다.
    if (status != ReportStatus.RECEIVED) {
      throw new ErrorException(ErrorCode.REPORT_ASSIGNMENT_CONFLICT);
    }

    // 담당자와 배정 시각을 기록하고 같은 변경에서 검토 중으로 전환한다.
    this.assignedAt = Objects.requireNonNull(assignedAt);
    this.assignee = operator;
    this.status = ReportStatus.UNDER_REVIEW;
  }

  public void updateReview(OperatorAccount operator, String internalReview, String publicResult) {
    requireAssignee(operator);
    if (status != ReportStatus.UNDER_REVIEW) {
      throw new ErrorException(ErrorCode.REPORT_REVIEW_CONFLICT);
    }

    // 내부 판단과 결과 문구를 저장하고 검토 중 상태를 유지한다.
    this.internalReview = internalReview;
    this.publicResult = publicResult;
  }

  public void resolve(OperatorAccount operator, ReportResultType requestedResult, Instant resolvedAt,
      BooleanSupplier hasLinkedSanction) {
    // 최초 확정과 재요청 모두 현재 담당자만 처리할 수 있다.
    requireAssignee(operator);
    Objects.requireNonNull(requestedResult);

    // 같은 결과의 재요청은 대상 참조가 이후 해제됐어도 기존 결과와 완료 시각을 반환한다.
    if (status == ReportStatus.RESOLVED && resultType == requestedResult) {
      return;
    }

    // 조치 적용은 해당 신고와 대상에 연결된 제재 이력이 있어야 확정할 수 있다.
    if (requestedResult == ReportResultType.ACTION_APPLIED && !hasLinkedSanction.getAsBoolean()) {
      throw new ErrorException(ErrorCode.REPORT_RESOLUTION_ACTION_REQUIRED);
    }
    if (status != ReportStatus.UNDER_REVIEW) {
      throw new ErrorException(ErrorCode.REPORT_RESOLUTION_CONFLICT);
    }

    // 저장한 검토 내용과 결과 문구를 유지하면서 결과 유형과 완료 시각을 함께 확정한다.
    this.resolvedAt = Objects.requireNonNull(resolvedAt);
    this.resultType = requestedResult;
    this.status = ReportStatus.RESOLVED;
  }

  private void requireAssignee(OperatorAccount operator) {
    // 관리자와 매니저 모두 현재 담당자인 경우에만 검토와 확정을 진행할 수 있다.
    if (!isAssignedTo(operator)) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
  }

  private boolean isAssignedTo(OperatorAccount operator) {
    Long operatorId = Objects.requireNonNull(operator.getOperatorId());
    return assignee != null && operatorId.equals(assignee.getOperatorId());
  }
}
