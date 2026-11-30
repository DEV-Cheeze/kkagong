package kkagong.be.domain.guest.service;

import java.time.Clock;
import java.time.Instant;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class FocusSettlementScheduler {

  private static final long INTERVAL_MS = 60_000L;

  private final InMemoryTimerStore timerStore;
  private final FocusSettlementService focusSettlementService;
  private final Clock clock;

  @Scheduled(fixedRate = INTERVAL_MS, initialDelay = INTERVAL_MS,
      scheduler = "focusSettlementTaskScheduler")
  public void settleRunningFocus() {
    Instant now = clock.instant();
    for (Long guestId : timerStore.runningFocusGuestIds()) {
      try {
        // 스냅샷을 만든 뒤 상태가 바뀌었는지는 settle()이 게스트 락 안에서 다시 확인한다.
        focusSettlementService.settle(guestId, now);
      } catch (RuntimeException exception) {
        log.warn("집중시간 정산 실패 guestId={}", guestId, exception);
      }
    }
  }
}
