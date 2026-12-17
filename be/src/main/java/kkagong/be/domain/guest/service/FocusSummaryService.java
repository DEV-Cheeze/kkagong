package kkagong.be.domain.guest.service;

import static kkagong.be.domain.guest.service.FocusSettlementService.FOCUS_ZONE;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import kkagong.be.domain.guest.dto.response.FocusSummaryResponse;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.entity.TimerState.Phase;
import kkagong.be.domain.timer.entity.TimerState.Status;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class FocusSummaryService {

  private final InMemoryVisitStore visitStore;
  private final InMemoryTimerStore timerStore;
  private final Clock clock;
  private final GuestSessionRecoveryService recoveryService;
  private final GuestStompSessionRegistry sessionRegistry;

  public FocusSummaryResponse getSummary(Long guestId) {
    Instant now = checkSessionBeforeRead(guestId);
    return timerStore.readLocked(guestId, current -> {
      TimerState runningFocus = current.filter(FocusSummaryService::isRunningFocus).orElse(null);

      LocalDate focusDate = LocalDate.ofInstant(now, FOCUS_ZONE);
      DailyFocusId focusId = new DailyFocusId(guestId, focusDate);
      long todayFocusMs = visitStore.findDailyFocusByKey(focusId);
      long visitFocusMs = calculateVisitFocusMs(guestId, runningFocus, now);

      if (runningFocus != null) {
        Instant unsettledFrom = unsettledFrom(runningFocus);
        Instant todayStart = focusDate.atStartOfDay(FOCUS_ZONE).toInstant();
        Instant todayFrom = unsettledFrom.isBefore(todayStart) ? todayStart : unsettledFrom;

        // 오늘 누적에는 서울 자정 이후의 미정산분을 더한다.
        todayFocusMs += elapsedMs(todayFrom, countedUntil(runningFocus, now));
      }
      return new FocusSummaryResponse(focusDate, todayFocusMs, visitFocusMs,
          visitStore.hasDiscardedFocus(focusId), visitStore.findVisitStartedAt(guestId));
    });
  }

  public VisitFocusSnapshot getVisitFocusSnapshot(Long guestId) {
    Instant now = checkSessionBeforeRead(guestId);
    // 방 화면에서 쓸 타이머 상태와 방문 누적을 같은 락에서 읽어 정산 시점이 어긋나지 않게 한다.
    return timerStore.readLocked(guestId, current -> {
      TimerState runningFocus = current.filter(FocusSummaryService::isRunningFocus).orElse(null);
      long visitFocusMs = calculateVisitFocusMs(guestId, runningFocus, now);
      return new VisitFocusSnapshot(current.orElse(null), visitFocusMs, now,
          visitStore.findVisitStartedAt(guestId));
    });
  }

  private Instant checkSessionBeforeRead(long guestId) {
    Instant now = clock.instant();
    // 단절 처리가 타이머 락을 사용하므로 먼저 반영하고, 누적 계산에도 같은 시각을 쓴다.
    sessionRegistry.expireInactiveSessions(guestId, now);
    recoveryService.expireGraceIfDue(guestId);
    return now;
  }

  private long calculateVisitFocusMs(Long guestId, TimerState runningFocus, Instant now) {
    long settledMs = visitStore.findVisitByGuestId(guestId);
    if (runningFocus == null) {
      return settledMs;
    }
    // 실행 중인 집중의 미정산분을 예정 종료 시각까지만 계산해 방문 누적에 더한다.
    return settledMs + elapsedMs(unsettledFrom(runningFocus), countedUntil(runningFocus, now));
  }

  private static boolean isRunningFocus(TimerState state) {
    return state.phase() == Phase.FOCUS && state.status() == Status.RUNNING;
  }

  private static Instant unsettledFrom(TimerState state) {
    return Objects.requireNonNullElse(state.lastSettledAt(), state.runningSince());
  }

  private static Instant countedUntil(TimerState state, Instant now) {
    return now.isBefore(state.endsAt()) ? now : state.endsAt();
  }

  private static long elapsedMs(Instant from, Instant until) {
    return Math.max(0L, Duration.between(from, until).toMillis());
  }

  public record VisitFocusSnapshot(
      TimerState timerState, long visitFocusMs, Instant serverNow, Instant visitStartedAt
  ) {
  }
}
