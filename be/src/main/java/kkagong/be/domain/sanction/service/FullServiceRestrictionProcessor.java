package kkagong.be.domain.sanction.service;

import java.time.Clock;
import java.time.Instant;
import kkagong.be.domain.room.service.RoomService;
import kkagong.be.domain.sanction.event.FullServiceRestrictionApplied;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.domain.timer.service.TimerService;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
@RequiredArgsConstructor
public class FullServiceRestrictionProcessor {

  private final InMemoryTimerStore timerStore;
  private final TimerService timers;
  private final GuestRestrictionService restrictions;
  private final GuestStompSessionRegistry sessions;
  private final RoomService rooms;
  private final Clock clock;

  @EventListener
  public void registerTimerPause(FullServiceRestrictionApplied event) {
    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
      private Runnable unlock;
      private Instant committedAt;

      @Override
      public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
      }

      @Override
      public void beforeCommit(boolean readOnly) {
        // 커밋을 앞두고 타이머 락을 잡아 정산이나 예약이 제재 적용 시각을 앞질러 반영되는 것을 막는다.
        unlock = timerStore.lockForCommit(event.guestId());
      }

      @Override
      public void afterCommit() {
        committedAt = clock.instant();
      }

      @Override
      public void afterCompletion(int status) {
        try {
          // 적용·감사 저장이 커밋된 경우에만 커밋 확인 시각까지 정산하고 타이머를 일시정지한다.
          if (committedAt != null && (event.expiresAt() == null || committedAt.isBefore(event.expiresAt()))) {
            timers.pauseForFullServiceRestriction(event.guestId(), committedAt);
          }
        } finally {
          if (unlock != null) {
            unlock.run();
          }
        }
      }
    });
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void revokeRealtimeAccess(FullServiceRestrictionApplied event) {
    long guestId = event.guestId();
    synchronized (restrictions.lockFor(guestId)) {
      // 타이머 락을 해제한 뒤 실시간 접근을 폐기한다. 지연 중 만료·해제된 경우에는 새 연결을 보존한다.
      if (restrictions.isFullServiceRestricted(guestId)) {
        sessions.closeForFullServiceRestriction(guestId);
        rooms.removeCurrentRoomAccess(guestId);
      }
    }
  }
}
