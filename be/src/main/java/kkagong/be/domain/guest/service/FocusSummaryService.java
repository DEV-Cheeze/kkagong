package kkagong.be.domain.guest.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;
import kkagong.be.domain.guest.dto.response.FocusSummaryResponse;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.entity.TimerState.Phase;
import kkagong.be.domain.timer.entity.TimerState.Status;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class FocusSummaryService {

  private static final ZoneId FOCUS_ZONE = ZoneId.of("Asia/Seoul");

  private final InMemoryVisitStore visitStore;
  private final InMemoryTimerStore timerStore;
  private final Clock clock;

  public FocusSummaryResponse getSummary(Long guestId) {
    return timerStore.readLocked(guestId, current -> {
      Instant now = clock.instant();
      TimerState runningFocus = current
          .filter(state -> state.phase() == Phase.FOCUS && state.status() == Status.RUNNING)
          .orElse(null);

      LocalDate focusDate = LocalDate.ofInstant(now, FOCUS_ZONE);
      long todayFocusMs = visitStore.findDailyFocusByKey(new DailyFocusId(guestId, focusDate));
      long visitFocusMs = visitStore.findVisitByGuestId(guestId);

      if (runningFocus != null) { //집중중이면서 실행중일 경우, 아직 집계되지 않은 진행중인 시간까지 추가 집계
        Instant unsettledFrom = Objects.requireNonNullElse(runningFocus.lastSettledAt(),
            runningFocus.runningSince()); //마지막으로 집계된 시간 - 혹시 모르니 lastSettledAt이 null이라면 runningSince()로 대체
        Instant countedUntil = now.isBefore(runningFocus.endsAt()) ? now : runningFocus.endsAt(); //집계 이후 흐른 시간
        Instant todayStart = focusDate.atStartOfDay(FOCUS_ZONE).toInstant();
        Instant todayFrom = unsettledFrom.isBefore(todayStart) ? todayStart : unsettledFrom; //미저장분이 어제부터였다면, 오늘 기준으로 다시 집계

        // 오늘 누적에는 서울 자정 이후분만, 방문 누적에는 실행 중인 미정산분 전체를 더한다.
        todayFocusMs += elapsedMs(todayFrom, countedUntil); //오늘 집계 : DB에 저장했던 수치 + 위 차이를 더함
        visitFocusMs += elapsedMs(unsettledFrom, countedUntil); //이번 방문 집계 : 순수 Ms로 더하기
      }
      return new FocusSummaryResponse(focusDate, todayFocusMs, visitFocusMs);
    });
  }

  private static long elapsedMs(Instant from, Instant until) {
    return Math.max(0L, Duration.between(from, until).toMillis());
  }
}
