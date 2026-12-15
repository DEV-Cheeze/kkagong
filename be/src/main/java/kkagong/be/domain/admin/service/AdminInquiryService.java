package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import kkagong.be.domain.admin.dto.response.AdminInquiryAssignmentResponse;
import kkagong.be.domain.admin.dto.response.AdminInquiryDetailResponse;
import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.AdminInquiryQueryRepository;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.inquiry.enums.InquiryStatus;
import kkagong.be.domain.inquiry.repository.InquiryRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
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
  private final Clock clock;

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public AdminInquiryListResponse getInquiries(String title, String authorNickname, Long inquiryId, int page, int size) {
    // 페이지 범위와 문의 번호를 검증한다.
    if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (inquiryId != null && inquiryId < 1)) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 검색어의 앞뒤 공백을 제거하고 목록과 전체 건수를 같은 DB 스냅샷에서 읽는다.
    String titleKeyword = title == null ? "" : title.strip();
    String authorKeyword = authorNickname == null ? "" : authorNickname.strip();
    var result = inquiryQueries.findInquiries(titleKeyword, authorKeyword, inquiryId, PageRequest.of(page, size));
    return new AdminInquiryListResponse(result.getContent(), result.getNumber(), result.getSize(),
        result.getTotalElements(), result.getTotalPages());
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
        answered ? inquiry.answeredAt() : null, answerDraft, publicAnswer, inquiry.internalMemo(),
        inquiry.attachments(), dailyFocus);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public AdminInquiryAssignmentResponse assignToSelf(Long inquiryId, Long operatorId, long sessionVersion) {
    // 문의 행을 잠근 뒤 배정 상태를 읽고 트랜잭션 커밋까지 잠금을 유지한다.
    var inquiry = inquiries.findByIdForUpdate(inquiryId)
        .orElseThrow(() -> new ErrorException(ErrorCode.INQUIRY_NOT_FOUND));

    // 잠금을 기다리는 동안 운영자 계정이나 세션이 무효화됐는지 다시 확인한다.
    var operator = operatorAccounts.findById(operatorId)
        .filter(account -> account.isEnabled() && account.getSessionVersion() == sessionVersion)
        .orElseThrow(() -> new ErrorException(ErrorCode.UNAUTHORIZED));

    // 첫 응답과 재요청의 배정 시각이 일치하도록 PostgreSQL의 마이크로초 정밀도로 기록한다.
    inquiry.assignTo(operator, clock.instant().truncatedTo(ChronoUnit.MICROS));
    return new AdminInquiryAssignmentResponse(inquiry.getInquiryId(), inquiry.getStatus(),
        inquiry.getAssignee().getOperatorId(), inquiry.getAssignedAt());
  }
}
