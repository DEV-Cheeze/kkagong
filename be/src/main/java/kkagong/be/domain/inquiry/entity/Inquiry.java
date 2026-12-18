package kkagong.be.domain.inquiry.entity;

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
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.inquiry.enums.InquiryStatus;
import kkagong.be.global.entity.BaseEntity;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "inquiry")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Inquiry extends BaseEntity {

  private static final int MAX_TITLE_LENGTH = 80;
  private static final int MAX_BODY_LENGTH = 3000;

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long inquiryId;

  // 게스트가 삭제되면 DB가 작성자 연결을 해제해 문의 보관 기준을 적용할 수 있게 한다.
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "guest_id", updatable = false)
  private Guest guest;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "assignee_operator_id")
  private OperatorAccount assignee;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 16)
  private InquiryStatus status;

  @Column(name = "title", length = MAX_TITLE_LENGTH)
  private String title;

  @Column(name = "body", length = MAX_BODY_LENGTH)
  private String body;

  // 완료된 사건 행을 보존하면서 원문이 파기된 시점을 표시한다.
  @Column(name = "original_purged_at")
  private Instant originalPurgedAt;

  // 답변 완료 시 공개할 내용과 운영 상세에서 사용할 메모를 별도로 저장한다.
  @Column(name = "public_answer", columnDefinition = "text")
  private String publicAnswer;

  @Column(name = "internal_memo", columnDefinition = "text")
  private String internalMemo;

  @Column(name = "assigned_at")
  private Instant assignedAt;

  // 계정 삭제 후 보관할 첨부의 기한은 이 완료 시각을 기준으로 계산한다.
  @Column(name = "answered_at")
  private Instant answeredAt;

  @Builder
  public Inquiry(Guest guest, String title, String body) {
    // 새 문의는 작성자와 입력 내용을 검증한 뒤 접수 상태로 시작한다.
    this.guest = Objects.requireNonNull(guest);
    this.title = normalizeText(title, MAX_TITLE_LENGTH);
    this.body = normalizeText(body, MAX_BODY_LENGTH);
    this.status = InquiryStatus.RECEIVED;
  }

  public void assignTo(OperatorAccount operator, Instant assignedAt) {
    // 현재 담당자의 재요청이면 기존 배정 시각과 문의 상태를 유지한다.
    if (isAssignedTo(operator)) {
      return;
    }

    // 접수 상태에서만 최초 배정을 확정하고 담당자·배정 시각과 함께 처리 중으로 전환한다.
    if (status != InquiryStatus.RECEIVED) {
      throw new ErrorException(ErrorCode.INQUIRY_ASSIGNMENT_CONFLICT);
    }
    updateAssignee(operator, assignedAt);
    this.status = InquiryStatus.IN_PROGRESS;
  }

  public boolean reassignTo(OperatorAccount operator, Instant assignedAt) {
    // 처리 중인 문의에서만 담당자를 바꿀 수 있다.
    if (status != InquiryStatus.IN_PROGRESS) {
      throw new ErrorException(ErrorCode.INQUIRY_REASSIGNMENT_CONFLICT);
    }
    if (isAssignedTo(operator)) {
      return false;
    }

    // 재배정 시 새 담당자와 배정 시각을 함께 갱신한다.
    updateAssignee(operator, assignedAt);
    return true;
  }

  public void saveAnswerDraft(OperatorAccount operator, String answerDraft) {
    requireEditableBy(operator);
    // 처리 중에는 답변 컬럼을 초안으로 사용한다. 게스트 조회는 답변 완료 시에만 이 값을 공개한다.
    this.publicAnswer = draftOrMemoText(answerDraft);
  }

  public void saveInternalMemo(OperatorAccount operator, String internalMemo) {
    requireEditableBy(operator);
    // 메모는 운영자 전용 컬럼에 저장해 공개 답변과 분리한다.
    this.internalMemo = draftOrMemoText(internalMemo);
  }

  public void confirmAnswer(OperatorAccount operator, Instant answeredAt) {
    requireAssignee(operator);

    // 담당자가 확정 요청을 다시 보내면 이미 저장된 답변과 완료 시각을 유지한다.
    if (status == InquiryStatus.ANSWERED) {
      return;
    }

    // 최초 확정에는 처리 중 상태와 저장된 답변 초안이 필요하다.
    if (status != InquiryStatus.IN_PROGRESS) {
      throw new ErrorException(ErrorCode.INQUIRY_ANSWER_CONFIRMATION_CONFLICT);
    }
    if (publicAnswer == null || publicAnswer.isBlank()) {
      throw new ErrorException(ErrorCode.INQUIRY_ANSWER_DRAFT_REQUIRED);
    }

    // 초안이 담긴 답변 컬럼을 그대로 쓰고 상태와 완료 시각을 한 번에 확정한다.
    this.answeredAt = Objects.requireNonNull(answeredAt);
    this.status = InquiryStatus.ANSWERED;
  }

  private void requireEditableBy(OperatorAccount operator) {
    requireAssignee(operator);
    if (status != InquiryStatus.IN_PROGRESS) {
      throw new ErrorException(ErrorCode.INQUIRY_EDIT_CONFLICT);
    }
  }

  private void requireAssignee(OperatorAccount operator) {
    // 관리자도 현재 담당자인 경우에만 문의 답변과 메모를 변경할 수 있다.
    if (!isAssignedTo(operator)) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
  }

  private static String draftOrMemoText(String text) {
    // 필드가 있어야 저장할 수 있고, 빈 문자열이나 공백만 입력하면 해당 항목을 비운다.
    if (text == null) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    return text.isBlank() ? null : text;
  }

  private boolean isAssignedTo(OperatorAccount operator) {
    Long operatorId = Objects.requireNonNull(operator.getOperatorId());
    return assignee != null && operatorId.equals(assignee.getOperatorId());
  }

  private void updateAssignee(OperatorAccount operator, Instant assignedAt) {
    this.assignedAt = Objects.requireNonNull(assignedAt);
    this.assignee = operator;
  }

  private static String normalizeText(String text, int maxLength) {
    // 앞뒤 공백을 제거한 뒤 문자 수를 검사한다. 본문의 내부 줄바꿈은 보존한다.
    String normalized = text == null ? "" : text.strip();
    if (normalized.isEmpty() || normalized.codePointCount(0, normalized.length()) > maxLength) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    return normalized;
  }
}
