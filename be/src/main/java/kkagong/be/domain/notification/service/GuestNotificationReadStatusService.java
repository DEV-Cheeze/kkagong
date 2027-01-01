package kkagong.be.domain.notification.service;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import kkagong.be.domain.notification.dto.response.GuestNotificationReadResponse;
import kkagong.be.domain.notification.repository.GuestNotificationRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class GuestNotificationReadStatusService {

  private final GuestNotificationRepository notifications;
  private final Clock clock;

  // 다른 탭이 먼저 갱신했다면 다음 조회에서 그 탭이 커밋한 읽음 시각을 읽는다.
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public GuestNotificationReadResponse markRead(long guestId, long notificationId) {
    var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var readAt = notifications.markRead(guestId, notificationId, now)
        .or(() -> notifications.markBroadcastRead(guestId, notificationId, now))
        .orElseThrow(() -> new ErrorException(ErrorCode.NOTIFICATION_NOT_FOUND));
    return new GuestNotificationReadResponse(notificationId, readAt);
  }
}
