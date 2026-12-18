package kkagong.be.domain.notification.service;

import java.util.concurrent.Executor;
import kkagong.be.domain.notification.event.GuestNotificationRequested;
import kkagong.be.domain.notification.repository.GuestNotificationRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@Profile("postgresql")
public class GuestNotificationListener {

  private final Executor executor;
  private final GuestNotificationRepository notifications;

  public GuestNotificationListener(@Qualifier("guestNotificationExecutor") Executor executor,
      GuestNotificationRepository notifications) {
    this.executor = executor;
    this.notifications = notifications;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onGuestNotificationRequested(GuestNotificationRequested event) {
    // 원본 트랜잭션의 커밋이 확인되면 별도 실행기에 저장을 맡긴다.
    try {
      executor.execute(() -> save(event));
    } catch (RuntimeException failure) {
      log.warn("게스트 알림 작업 등록 실패. guestId={}, type={}, sourceId={}, errorType={}",
          event.guestId(), event.type(), event.sourceId(), failure.getClass().getSimpleName());
    }
  }

  private void save(GuestNotificationRequested event) {
    try {
      notifications.saveIfAbsent(event.guestId(), event.type(), event.sourceId(), event.createdAt());
    } catch (RuntimeException failure) {
      // 저장 실패는 이미 확정된 접수·처리 결과에 영향을 주지 않는다.
      log.warn("게스트 알림 저장 실패. guestId={}, type={}, sourceId={}",
          event.guestId(), event.type(), event.sourceId(), failure);
    }
  }
}
