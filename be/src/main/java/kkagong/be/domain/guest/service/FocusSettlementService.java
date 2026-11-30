package kkagong.be.domain.guest.service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.entity.TimerState.Phase;
import kkagong.be.domain.timer.entity.TimerState.Status;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class FocusSettlementService {

  private static final ZoneId FOCUS_ZONE = ZoneId.of("Asia/Seoul");

  private final InMemoryTimerStore timerStore;
  private final InMemoryVisitStore visitStore;

  public Optional<TimerState> settle(Long guestId, Instant at) {
    // 같은 게스트 락에서 누적값과 미저장 키를 반영한 뒤 타이머의 정산 시각을 저장한다.
    return timerStore.updateIfPresent(guestId, state -> settleRunningFocus(guestId, state, at));
  }

  private TimerState settleRunningFocus(Long guestId, TimerState state, Instant at) {
    if (state.phase() != Phase.FOCUS || state.status() != Status.RUNNING) {
      return state;
    }

    Instant from = Objects.requireNonNullElse(state.lastSettledAt(), state.runningSince()); //null값 들어올거 대비
    Instant until = at.isBefore(state.endsAt()) ? at : state.endsAt(); //이미 끝난거라면 ends.At()으로 맞추기
    long elapsedMs = Duration.between(from, until).toMillis(); //두 시간 차 계산
    if (elapsedMs <= 0) { //0보다 같거나 작을경우 그냥 리턴
      return state;
    }

    // 실제 반영한 밀리초만큼 기준을 옮겨 밀리초 미만의 시간이 다음 정산으로 이어진다.
    Instant settledThrough = from.plusMillis(elapsedMs); //시간 차이
    TimerState settledState = state.withLastSettledAt(settledThrough); //마지막 갱신 시간 업데이트
    visitStore.addSettledFocus(guestId, splitByDate(from, settledThrough)); //시간 차이 더하기
    return settledState;
  }

  private static Map<LocalDate, Long> splitByDate(Instant from, Instant until) {
    Map<LocalDate, Long> focusMsByDate = new LinkedHashMap<>();
    Instant sliceFrom = from;
    long elapsedBeforeSliceMs = 0L;

    while (sliceFrom.isBefore(until)) { //그래도 before이면 다음날로 계산
      LocalDate date = LocalDate.ofInstant(sliceFrom, FOCUS_ZONE);
      Instant nextMidnight = date.plusDays(1).atStartOfDay(FOCUS_ZONE).toInstant(); //from의 다음날 자정
      Instant sliceUntil = until.isBefore(nextMidnight) ? until : nextMidnight; //업데이트 된 시각이 다음 날짜일 경우 다음날로, 아니면 그대로

      // 날짜 경계까지의 누적 경과시간 차이를 사용해 날짜별 합계를 전체 실행분과 맞춘다.
      long elapsedThroughSliceMs = Duration.between(from, sliceUntil).toMillis(); //시간 차 구하기
      long sliceMs = elapsedThroughSliceMs - elapsedBeforeSliceMs; //시간차이 계산
      if (sliceMs > 0) {
        focusMsByDate.put(date, sliceMs); //date계산
      }
      elapsedBeforeSliceMs = elapsedThroughSliceMs;
      sliceFrom = sliceUntil; //다음날로 넘기고
    }

    return focusMsByDate;
  }
}
