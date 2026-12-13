package kkagong.be.global.metrics;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Component;

@Component
public class RecentGuestActivity {

  private static final Duration ACTIVE_WINDOW = Duration.ofMinutes(2);

  private final ConcurrentMap<Long, Instant> lastSignalByGuestId = new ConcurrentHashMap<>();

  public void record(long guestId, Instant signalAt) {
    // 각 탭의 정상 신호를 같은 게스트 항목에 기록한다.
    lastSignalByGuestId.put(guestId, signalAt);
  }

  public long activeGuestCount(Instant now) {
    Instant cutoff = now.minus(ACTIVE_WINDOW);
    // 정리 작업이 늦어도 조회 시각 기준으로 2분이 지난 게스트는 제외한다.
    return lastSignalByGuestId.values().stream()
        .filter(signalAt -> signalAt.isAfter(cutoff))
        .count();
  }

  public void discardExpired(Instant now) {
    Instant cutoff = now.minus(ACTIVE_WINDOW);
    lastSignalByGuestId.forEach((guestId, signalAt) -> {
      if (!signalAt.isAfter(cutoff)) {
        // 순회 중 새 신호가 기록됐다면 그 값은 유지한다.
        lastSignalByGuestId.remove(guestId, signalAt);
      }
    });
  }

  public void remove(long guestId) {
    lastSignalByGuestId.remove(guestId);
  }
}
