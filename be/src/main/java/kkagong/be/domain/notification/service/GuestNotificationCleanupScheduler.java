package kkagong.be.domain.notification.service;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import kkagong.be.domain.notification.repository.GuestNotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile("postgresql")
@RequiredArgsConstructor
public class GuestNotificationCleanupScheduler {

  private final GuestNotificationRepository notifications;
  private final Clock clock;

  @Scheduled(cron = "${kkagong.notification.expiration-cleanup-cron:0 10 * * * *}", zone = "Asia/Seoul",
      scheduler = "guestNotificationCleanupTaskScheduler")
  public void deleteExpiredNotifications() {
    // 조회와 동일하게 PostgreSQL의 마이크로초 정밀도로 내림해 만료 직전 알림을 보존한다.
    notifications.deleteExpired(clock.instant().truncatedTo(ChronoUnit.MICROS));
  }
}
