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

  @Column(name = "title", nullable = false, length = MAX_TITLE_LENGTH)
  private String title;

  @Column(name = "body", nullable = false, length = MAX_BODY_LENGTH)
  private String body;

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
