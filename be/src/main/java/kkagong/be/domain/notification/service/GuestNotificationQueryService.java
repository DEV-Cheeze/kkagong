package kkagong.be.domain.notification.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import kkagong.be.domain.notification.dto.response.GuestNotificationListResponse;
import kkagong.be.domain.notification.dto.response.GuestNotificationListResponse.NotificationItem;
import kkagong.be.domain.notification.dto.response.GuestNotificationListResponse.SanctionSource;
import kkagong.be.domain.notification.dto.response.GuestNotificationUnreadCountResponse;
import kkagong.be.domain.notification.repository.GuestNotificationQueryRepository;
import kkagong.be.domain.notification.repository.GuestNotificationQueryRepository.NotificationRow;
import kkagong.be.domain.sanction.enums.GuestAccessScope;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class GuestNotificationQueryService {

  private static final int MAX_PAGE_SIZE = 100;

  private final GuestNotificationQueryRepository notifications;
  private final Clock clock;

  @Transactional(readOnly = true)
  public GuestNotificationListResponse getNotifications(long guestId, int page, int size) {
    long offset = (long) page * size;
    if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || offset > Integer.MAX_VALUE) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 요청보다 한 건 더 조회해 다음 페이지 유무를 판단하고, 응답은 요청한 건수로 제한한다.
    var rows = notifications.findOwnedNotifications(guestId, checkedAt(), offset, size + 1);
    var items = rows.stream().limit(size)
        .map(row -> new NotificationItem(row.id(), row.type(), message(row), row.createdAt(), row.readAt(), row.source()))
        .toList();
    return new GuestNotificationListResponse(items, page, size, rows.size() > size);
  }

  @Transactional(readOnly = true)
  public GuestNotificationUnreadCountResponse getUnreadCount(long guestId) {
    return new GuestNotificationUnreadCountResponse(notifications.countUnread(guestId, checkedAt()));
  }

  private Instant checkedAt() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }

  private String message(NotificationRow row) {
    // 원본이 없어도 유형에 맞는 기본 안내는 알림함에 표시한다.
    return switch (row.type()) {
      case INQUIRY_RECEIVED -> "문의가 접수됐어요.";
      case INQUIRY_ANSWERED -> "문의에 답변이 등록됐어요.";
      case REPORT_RECEIVED -> "신고가 접수됐어요.";
      case REPORT_RESOLVED -> "신고 처리가 완료됐어요.";
      case SANCTION_APPLIED -> "운영 조치가 적용됐어요.";
      case SANCTION_RELEASED -> row.source() instanceof SanctionSource sanction
          && sanction.accessScopeAfterRelease() == GuestAccessScope.PRIVATE_STUDY
          ? "개인 공부를 다시 이용할 수 있어요." : "이용 제한이 해제됐어요.";
      case NOTICE_PUBLISHED -> "새 공지가 게시됐어요.";
    };
  }
}
