package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import kkagong.be.domain.admin.dto.response.AdminInquiryAnswerConfirmationResponse;
import kkagong.be.domain.admin.dto.response.AdminInquiryAssignmentResponse;
import kkagong.be.domain.admin.dto.response.AdminInquiryDetailResponse;
import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse;
import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse.Assignee;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.Decision;
import kkagong.be.domain.admin.entity.InquiryReassignmentAudit;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.AdminInquiryQueryRepository;
import kkagong.be.domain.admin.repository.CaseEvidenceRetentionRepository;
import kkagong.be.domain.admin.repository.InquiryReassignmentAuditRepository;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.inquiry.entity.Inquiry;
import kkagong.be.domain.inquiry.enums.InquiryStatus;
import kkagong.be.domain.inquiry.repository.InquiryRepository;
import kkagong.be.domain.notification.enums.GuestNotificationType;
import kkagong.be.domain.notification.event.GuestNotificationRequested;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminInquiryService {

  private static final int MAX_PAGE_SIZE = 100;
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

  private final AdminInquiryQueryRepository inquiryQueries;
  private final InquiryRepository inquiries;
  private final AdminDailyFocusService dailyFocusService;
  private final OperatorAccountRepository operatorAccounts;
  private final InquiryReassignmentAuditRepository reassignmentAudits;
  private final CaseEvidenceRetentionRepository retentions;
  private final CaseEvidencePurgePlanner evidencePurgePlanner;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public AdminInquiryListResponse getInquiries(String title, String authorNickname, Long authorGuestId, Long inquiryId,
      int page, int size) {
    // 페이지 범위와 검색에 사용하는 식별자를 검증한다.
    if (page < 0 || size < 1 || size > MAX_PAGE_SIZE
        || (inquiryId != null && inquiryId < 1) || (authorGuestId != null && authorGuestId < 1)) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 검색어의 앞뒤 공백을 제거하고 목록과 전체 건수를 같은 DB 스냅샷에서 읽는다.
    String titleKeyword = title == null ? "" : title.strip();
    String authorKeyword = authorNickname == null ? "" : authorNickname.strip();
    var result = inquiryQueries.findInquiries(titleKeyword, authorKeyword, authorGuestId, inquiryId,
        PageRequest.of(page, size));
    return new AdminInquiryListResponse(result.getContent(), result.getNumber(), result.getSize(),
        result.getTotalElements(), result.getTotalPages());
  }

  @Transactional(readOnly = true)
  public List<Assignee> getAssigneeCandidates() {
    return inquiryQueries.findAssigneeCandidates();
  }

  @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
  public AdminInquiryDetailResponse getInquiry(Long inquiryId, Long operatorId, OperatorRole operatorRole) {
    // 요청 시점의 담당자를 기준으로 상세를 읽고, 조회 대상이 없을 때 권한 부족과 미존재를 구분한다.
    boolean administrator = operatorRole == OperatorRole.ADMIN;
    var inquiry = inquiryQueries.findAccessibleInquiry(inquiryId, operatorId, administrator)
        .orElseThrow(() -> new ErrorException(
            inquiries.existsById(inquiryId) ? ErrorCode.FORBIDDEN : ErrorCode.INQUIRY_NOT_FOUND));
    var summary = inquiry.summary();

    // 접수 시각을 서울 날짜로 변환해 작성자의 해당 일자 저장분과 정산 대기분을 조회한다.
    LocalDate focusDate = LocalDate.ofInstant(summary.createdAt(), SEOUL);
    var dailyFocus = summary.author() == null ? null
        : dailyFocusService.getDailyFocusForDate(summary.author().guestId(), focusDate).orElse(null);

    // 같은 답변 컬럼을 처리 중에는 초안으로, 답변 완료 후에는 확정 답변으로 반환한다.
    boolean answered = summary.status() == InquiryStatus.ANSWERED;
    String answerDraft = summary.status() == InquiryStatus.IN_PROGRESS ? inquiry.publicAnswer() : null;
    String publicAnswer = answered ? inquiry.publicAnswer() : null;

    return new AdminInquiryDetailResponse(summary.inquiryId(), summary.title(), inquiry.body(), summary.author(),
        summary.status(), summary.assignee(), summary.createdAt(), inquiry.assignedAt(),
        answered ? summary.answeredAt() : null, answerDraft, publicAnswer, inquiry.internalMemo(),
        inquiry.attachments(), dailyFocus);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public AdminInquiryAssignmentResponse assignToSelf(Long inquiryId, Long operatorId, long sessionVersion) {
    var inquiry = lockInquiry(inquiryId);
    var operator = requireSessionOperator(operatorId, sessionVersion);

    // 첫 응답과 재요청의 배정 시각이 일치하도록 PostgreSQL의 마이크로초 정밀도로 기록한다.
    inquiry.assignTo(operator, clock.instant().truncatedTo(ChronoUnit.MICROS));
    return assignmentResponse(inquiry);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public AdminInquiryAssignmentResponse reassign(Long inquiryId, Long actorOperatorId, OperatorRole actorRole,
      long sessionVersion, Long assigneeOperatorId, String reason) {
    // 행 잠금 전에 관리자 권한과 재배정에 필요한 입력을 확인한다.
    if (actorRole != OperatorRole.ADMIN) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
    if (assigneeOperatorId == null || assigneeOperatorId < 1 || reason == null || reason.isBlank()) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 운영 계정이 삭제되면 문의의 담당 참조가 갱신되므로 새 담당자 행을 먼저 잠근다.
    var newAssignee = operatorAccounts.findEnabledByIdForShare(assigneeOperatorId)
        .orElseThrow(() -> new ErrorException(ErrorCode.INQUIRY_ASSIGNEE_NOT_FOUND));
    var inquiry = lockInquiry(inquiryId);
    requireSessionOperator(actorOperatorId, sessionVersion);

    // 잠근 문의의 현재 담당자와 재배정 시각을 읽고 처리 중이면 새 담당자를 적용한다.
    var previousAssignee = inquiry.getAssignee();
    Long previousAssigneeId = previousAssignee == null ? null : previousAssignee.getOperatorId();
    var changedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
    if (inquiry.reassignTo(newAssignee, changedAt)) {
      // 담당자가 바뀐 경우에만 변경 시각과 사유를 감사에 남긴다. 두 변경은 함께 커밋된다.
      reassignmentAudits.save(new InquiryReassignmentAudit(inquiryId, actorOperatorId, previousAssigneeId,
          newAssignee.getOperatorId(), reason.strip(), changedAt));
    }
    return assignmentResponse(inquiry);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void saveAnswerDraft(Long inquiryId, Long operatorId, long sessionVersion, String answerDraft) {
    // 배정·재배정과 동일한 문의 행을 잠근 뒤 현재 세션을 확인하고 초안을 저장한다.
    var inquiry = lockInquiry(inquiryId);
    var operator = requireSessionOperator(operatorId, sessionVersion);
    inquiry.saveAnswerDraft(operator, answerDraft);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void saveInternalMemo(Long inquiryId, Long operatorId, long sessionVersion, String internalMemo) {
    // 행 잠금 아래 최신 담당자와 상태를 기준으로 내부 메모를 저장한다.
    var inquiry = lockInquiry(inquiryId);
    var operator = requireSessionOperator(operatorId, sessionVersion);
    inquiry.saveInternalMemo(operator, internalMemo);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public AdminInquiryAnswerConfirmationResponse confirmAnswer(Long inquiryId, Long operatorId, long sessionVersion) {
    // 배정·초안 저장과 동일한 행을 잠근 뒤 최신 문의와 운영 세션을 확인한다.
    var inquiry = lockInquiry(inquiryId);
    var operator = requireSessionOperator(operatorId, sessionVersion);

    boolean alreadyAnswered = inquiry.getAnsweredAt() != null;
    // 첫 응답과 재요청의 완료 시각이 일치하도록 DB와 같은 마이크로초 정밀도로 넘긴다.
    inquiry.confirmAnswer(operator, clock.instant().truncatedTo(ChronoUnit.MICROS));
    // 문의 행 잠금 안에서 이미 승인된 원문·첨부의 파기 기한을 답변 완료 시각으로 채운다.
    var approvedRetentions = retentions.findInquiryRetentions(inquiry, Decision.APPROVED);
    approvedRetentions.forEach(CaseEvidenceRetention::recordPurgeDeadlineAfterCompletion);

    boolean accountDeleted = inquiry.getGuest() == null;
    Instant now = clock.instant();
    // 삭제된 게스트의 문의가 처음 완료되면 갱신된 승인 기한으로 원문과 첨부를 판정한다.
    if (!alreadyAnswered && accountDeleted) {
      evidencePurgePlanner.classifyCompletedInquiry(inquiry, approvedRetentions, now);
    }
    if (!alreadyAnswered && !accountDeleted) {
      // 최초 확정에만 발행하며, 비동기 저장 시 수신자 삭제 여부를 다시 확인한다.
      events.publishEvent(new GuestNotificationRequested(inquiry.getGuest().getGuestId(),
          GuestNotificationType.INQUIRY_ANSWERED, inquiryId, inquiry.getAnsweredAt()));
    }

    // 답변 확정과 재요청에서도 상세 조회와 같은 기준으로 답변 텍스트를 공개한다.
    Instant approvedPurgeAt = approvedRetentions.stream().filter(retention -> retention.getInquiry() != null)
        .findFirst().map(CaseEvidenceRetention::getPurgeAt).orElse(null);
    boolean answerReadable = inquiry.getOriginalPurgedAt() == null
        && CaseEvidenceRetention.allowsReadAt(accountDeleted, inquiry.getAnsweredAt(), approvedPurgeAt, now);
    return new AdminInquiryAnswerConfirmationResponse(inquiry.getInquiryId(), inquiry.getStatus(),
        answerReadable ? inquiry.getPublicAnswer() : null, inquiry.getAnsweredAt());
  }

  private Inquiry lockInquiry(Long inquiryId) {
    // 동일 문의의 변경 요청이 최신 상태를 확인하도록 커밋까지 문의 행의 잠금을 유지한다.
    return inquiries.findByIdForUpdate(inquiryId)
        .orElseThrow(() -> new ErrorException(ErrorCode.INQUIRY_NOT_FOUND));
  }

  private OperatorAccount requireSessionOperator(Long operatorId, long sessionVersion) {
    // 잠금을 기다리는 동안 운영자 계정이나 세션 버전이 무효화됐는지 확인한다.
    return operatorAccounts.findById(operatorId)
        .filter(account -> account.isEnabled() && account.getSessionVersion() == sessionVersion)
        .orElseThrow(() -> new ErrorException(ErrorCode.UNAUTHORIZED));
  }

  private AdminInquiryAssignmentResponse assignmentResponse(Inquiry inquiry) {
    return new AdminInquiryAssignmentResponse(inquiry.getInquiryId(), inquiry.getStatus(),
        inquiry.getAssignee().getOperatorId(), inquiry.getAssignedAt());
  }
}
