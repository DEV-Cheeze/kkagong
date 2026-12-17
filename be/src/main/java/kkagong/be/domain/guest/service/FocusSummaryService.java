package kkagong.be.domain.guest.service;

import static kkagong.be.domain.guest.service.FocusSettlementService.FOCUS_ZONE;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import kkagong.be.domain.guest.dto.response.FocusHistoryResponse;
import kkagong.be.domain.guest.dto.response.FocusHistoryResponse.DailyFocus;
import kkagong.be.domain.guest.dto.response.FocusSummaryResponse;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.repository.DailyFocusRepository;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.entity.TimerState.Phase;
import kkagong.be.domain.timer.entity.TimerState.Status;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class FocusSummaryService {

  private static final int MAX_HISTORY_DAYS = 62;

  private final InMemoryVisitStore visitStore;
  private final InMemoryTimerStore timerStore;
  private final Clock clock;
  private final GuestSessionRecoveryService recoveryService;
  private final GuestStompSessionRegistry sessionRegistry;
  private final DailyFocusRepository dailyFocusRepository;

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

  public FocusHistoryResponse getHistory(long guestId, LocalDate from, LocalDate to) {
    Instant now = clock.instant();
    if (from == null && to == null) {
      to = LocalDate.ofInstant(now, FOCUS_ZONE);
      from = to.minusDays(6);
    }
    if (from == null || to == null || from.getYear() < 1 || to.getYear() > 9999
        || to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= MAX_HISTORY_DAYS) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    checkSessionBeforeRead(guestId, now);
    // 차트의 첫 표시일도 전날과 비교하도록 앞 날짜를 같은 쿼리로 읽는다.
    LocalDate previousDay = from.minusDays(1);
    Map<LocalDate, Long> focusByDate = readHistoryTotals(guestId, previousDay, to, now);
    List<DailyFocus> days = from.datesUntil(to.plusDays(1))
        .map(date -> new DailyFocus(date, focusByDate.getOrDefault(date, 0L)))
        .toList();
    long totalMs = days.stream().mapToLong(DailyFocus::focusMs).sum();
    // 기록 없는 날짜도 평균에 포함하고 비교용 전날은 합계와 평균에서 제외한다.
    return new FocusHistoryResponse(from, to, days, focusByDate.getOrDefault(previousDay, 0L),
        totalMs, totalMs / days.size());
  }

  private Map<LocalDate, Long> readHistoryTotals(long guestId, LocalDate from, LocalDate to,
      Instant now) {
    while (true) {
      long version = visitStore.focusPersistenceVersion(guestId);
      Map<LocalDate, Long> totals = new HashMap<>();
      dailyFocusRepository.findSavedTotalsBetween(guestId, from, to)
          .forEach(row -> totals.put(row.getFocusDate(), row.getTotalFocusMs()));

      // DB는 락 밖에서 한 번에 읽고, 정산분과 현재 구간은 같은 게스트 락에서 합친다.
      timerStore.runWithExistingLock(guestId, () -> {
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
          long savedMs = totals.getOrDefault(date, 0L);
          totals.put(date, visitStore.mergePendingFocus(new DailyFocusId(guestId, date), savedMs));
        }
        timerStore.find(guestId).filter(FocusSummaryService::isRunningFocus).ifPresent(state ->
            FocusSettlementService.splitByDate(unsettledFrom(state), countedUntil(state, now))
                .forEach((date, elapsedMs) -> {
                  if (!date.isBefore(from) && !date.isAfter(to)) {
                    totals.merge(date, elapsedMs, Long::sum);
                  }
                }));
      });
      // DB를 읽은 뒤 배치가 메모리 대기분을 비웠다면 최신 DB 값으로 다시 계산한다.
      if (version == visitStore.focusPersistenceVersion(guestId)) {
        return totals;
      }
    }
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
    checkSessionBeforeRead(guestId, now);
    return now;
  }

  private void checkSessionBeforeRead(long guestId, Instant now) {
    // 단절 처리가 타이머 락을 사용하므로 먼저 반영하고, 누적 계산에도 같은 시각을 쓴다.
    sessionRegistry.expireInactiveSessions(guestId, now);
    recoveryService.expireGraceIfDue(guestId);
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
