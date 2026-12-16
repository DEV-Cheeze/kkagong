package kkagong.be.domain.timer.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import kkagong.be.domain.guest.service.FocusSettlementService;
import kkagong.be.domain.sanction.service.GuestRestrictionService;
import kkagong.be.domain.timer.dto.request.TimerActionRequest;
import kkagong.be.domain.timer.dto.response.TimerInfoResponse;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.entity.TimerState.Phase;
import kkagong.be.domain.timer.entity.TimerState.Status;
import kkagong.be.domain.timer.enums.TimerAction;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.stomp.event.FirstGuestSessionConnected;
import kkagong.be.global.stomp.event.LastGuestSessionDisconnected;
import kkagong.be.global.task.TimerTaskManager;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TimerService {

  private static final Duration TIMER_RECOVERY_WINDOW = Duration.ofHours(24);

  private final InMemoryTimerStore inMemoryTimerStore;
  private final TimerTaskManager taskManager;
  private final Clock clock;
  private final TaskService taskService;
  private final TimerStatePublisher publisher;
  private final FocusSettlementService focusSettlementService;
  private final GuestRestrictionService restrictions;

  public void action(Long guestId, TimerActionRequest request){
    TimerAction action = request.action();

    switch (action){
      case START -> start(guestId, request.intervalId());
      case PAUSE -> pause(guestId, request.intervalId());
      case RESUME -> resume(guestId, request.intervalId());
      case STOP -> stop(guestId, request.intervalId());
      case SKIP -> skip(guestId, request.intervalId());
    }


  }

  public void start(Long guestId, UUID requestedIntervalId) { // 타이머 시작, READY 상태일 때, 처음일 경우 객체 생성
    Instant now = taskService.checkSessionInactivity(guestId);
    UUID newIntervalId = UUID.randomUUID();
    AtomicBoolean intervalExpired = new AtomicBoolean();

    updateFromGuestRequest(guestId, current -> {
      TimerState state = current.orElseGet(() -> taskService.readyFocus(guestId, 0));

      // 늦은 조작보다 현재 구간의 자연 종료를 먼저 반영한다.
      if (state.isDue(now)) {
        intervalExpired.set(true);
        return taskService.nextAfterNaturalEnd(guestId, state);
      }

      if (!Objects.equals(requestedIntervalId, state.intervalId())) { //동시성 제어
        throw new ErrorException(ErrorCode.TIMER_INTERVAL_MISMATCH);
      }

      if (state.status() == TimerState.Status.RUNNING) {
        return state; // 같은 구간의 중복 시작
      }

      if (state.status() != TimerState.Status.READY) { //상태가 맞지 않을 경우
        throw new ErrorException(ErrorCode.INVALID_TIMER_STATE);
      }

      // 새 집중에는 최신 길이와 현재 주기의 완료 횟수를 적용한다.
      if (current.isPresent() && state.phase() == Phase.FOCUS) {
        state = taskService.readyFocus(guestId, state.completedFocusCount());
      }
      TimerState running = state.start(newIntervalId, now);
      taskService.scheduleEndTask(guestId, running);
      return running;
    }, updated -> {
      rejectExpiredAction(guestId, updated, intervalExpired.get());
      // 이번 요청에서 새 구간을 만든 경우에만 저장된 RUNNING을 알린다.
      if (newIntervalId.equals(updated.intervalId())) {
        taskService.publishRunning(guestId, updated, updated.runningSince());
      }
    });
  }

  public void pause(Long guestId, UUID requestedIntervalId) {
    if(requestedIntervalId == null){
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    Instant now = taskService.checkSessionInactivity(guestId);
    AtomicBoolean pausedNow = new AtomicBoolean();
    AtomicBoolean intervalExpired = new AtomicBoolean();

    updateFromGuestRequest(guestId, current -> {
      TimerState state = current.orElseThrow(() -> new ErrorException(ErrorCode.TIMER_INTERVAL_MISMATCH));
      if (state.isDue(now)) {
        intervalExpired.set(true);
        return taskService.nextAfterNaturalEnd(guestId, state);
      }

      if(!Objects.equals(state.intervalId(), requestedIntervalId)) {
        throw new ErrorException(ErrorCode.TIMER_INTERVAL_MISMATCH);
      }

      if(state.status() == Status.READY) {
        throw new ErrorException(ErrorCode.INVALID_TIMER_STATE);
      }

      if(state.status() == Status.PAUSED) {
        return state;
      }

      pausedNow.set(true);
      return pauseRunningTimer(guestId, state, now);
    }, updated -> {
      rejectExpiredAction(guestId, updated, intervalExpired.get());
      // 실제로 PAUSED로 바뀐 요청만 발행한다. 이 호출까지 게스트 락에 포함된다.
      if (pausedNow.get()) {
        onPauseSaved(guestId, updated);
      }
    });
  }

  @EventListener
  public void pauseOnDisconnect(LastGuestSessionDisconnected event) {
    long guestId = event.guestId();
    Instant disconnectedAt = event.disconnectedAt();
    AtomicBoolean changed = new AtomicBoolean();

    // 기존 타이머의 게스트 락 안에서 처리해 종료 예약이나 수동 조작이 사이에 끼어들지 않게 한다.
    inMemoryTimerStore.updateIfPresent(guestId, current -> {
      TimerState paused = pauseAt(guestId, current, disconnectedAt);
      changed.set(paused != current);
      return paused;
    }, updated -> {
      // 좌석·방문 유예와 별개로 단절 시각부터 기존 타이머를 보관한다.
      inMemoryTimerStore.retainForRecovery(guestId, disconnectedAt.plus(TIMER_RECOVERY_WINDOW));
      if (!changed.get()) {
        return;
      }
      // 중간에 거친 구간의 예약을 만들지 않고, 최종으로 저장된 일시정지 또는 대기 상태를 알린다.
      if (updated.status() == Status.PAUSED) {
        onPauseSaved(guestId, updated);
      } else {
        taskService.onNaturalEndSaved(guestId, updated);
      }
    });
  }

  @EventListener
  public void recoverOnFirstConnection(FirstGuestSessionConnected event) {
    // 기한 안에 복구한 PAUSED 상태는 그대로 두고 사용자의 RESUME 요청을 기다린다.
    inMemoryTimerStore.recoverOnReconnect(event.guestId());
  }

  public void pauseForFullServiceRestriction(long guestId, Instant committedAt) {
    // 단절 복구 기한과 별개로 잔여시간을 보존한다. 이용이 다시 허용되면 같은 구간을 수동으로 재개한다.
    inMemoryTimerStore.updateIfPresent(guestId, current -> pauseAt(guestId, current, committedAt),
        updated -> taskManager.cancelEndTask(guestId));
  }

  private TimerState pauseAt(long guestId, TimerState current, Instant pausedAt) {
    // 이미 끝난 구간을 먼저 반영한다. 자동 전환으로 시작한 구간도 같은 기준 시각에 멈춘다.
    TimerState state = completeExpiredIntervals(guestId, current, pausedAt);
    return state.status() == Status.RUNNING ? pauseRunningTimer(guestId, state, pausedAt) : state;
  }

  private TimerState pauseRunningTimer(Long guestId, TimerState state, Instant pausedAt) {
    // 집중은 일시정지 시각까지만 정산한다. 휴식은 정산 서비스에서 누적 대상에서 제외한다.
    focusSettlementService.settle(guestId, pausedAt);

    // 현재 구간의 실제 실행 시각부터 잔여시간을 계산한다.
    Instant remainingFrom = pausedAt.isBefore(state.runningSince()) ? state.runningSince() : pausedAt;
    long remainingMs = Duration.between(remainingFrom, state.endsAt()).toMillis();
    return new TimerState(state.intervalId(), state.phase(), Status.PAUSED, state.durationMs(),
        null, null, remainingMs, state.appliedDurations(), state.completedFocusCount());
  }

  private void onPauseSaved(Long guestId, TimerState paused) {
    // 잔여시간을 저장한 뒤 이전 종료 예약을 취소하고 확정된 일시정지를 알린다.
    taskManager.cancelEndTask(guestId);
    publisher.publishPaused(guestId, paused);
  }

  public void resume(Long guestId, UUID requestedIntervalId) {

    if(requestedIntervalId == null){
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    Instant now = taskService.checkSessionInactivity(guestId);
    AtomicBoolean intervalExpired = new AtomicBoolean();
    updateFromGuestRequest(guestId, current -> {
      TimerState state = current.orElseThrow(() -> new ErrorException(ErrorCode.TIMER_INTERVAL_MISMATCH));
      if (state.isDue(now)) {
        intervalExpired.set(true);
        return taskService.nextAfterNaturalEnd(guestId, state);
      }

      if(!Objects.equals(state.intervalId(), requestedIntervalId)) {
        throw new ErrorException(ErrorCode.TIMER_INTERVAL_MISMATCH);
      }

      if(state.status() != Status.PAUSED) {
        throw new ErrorException(ErrorCode.INVALID_TIMER_STATE);
      }

      // 같은 구간을 고정된 잔여시간부터 재개하며 완료 횟수를 이어간다.
      TimerState resumed = new TimerState(
          state.intervalId(),
          state.phase(),
          Status.RUNNING,
          state.durationMs(),
          now,
          now.plusMillis(state.pausedRemainingMs()),
          null,
          state.appliedDurations(),
          state.completedFocusCount()
      );
      taskService.scheduleEndTask(guestId, resumed);
      return resumed;
    }, updated -> {
      rejectExpiredAction(guestId, updated, intervalExpired.get());
      // 앞선 PAUSE가 같은 락 안에서 발행을 끝낸 뒤 재개된 RUNNING을 보낸다.
      taskService.publishRunning(guestId, updated, updated.runningSince());
    });
  }

  public void stop(Long guestId, UUID requestedIntervalId) {
    if (requestedIntervalId == null) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    Instant now = taskService.checkSessionInactivity(guestId);
    AtomicBoolean intervalExpired = new AtomicBoolean();
    updateFromGuestRequest(guestId, current -> {
      TimerState state = current.orElseThrow(
          () -> new ErrorException(ErrorCode.TIMER_INTERVAL_MISMATCH));
      if (state.isDue(now)) {
        intervalExpired.set(true);
        return taskService.nextAfterNaturalEnd(guestId, state);
      }

      if (!Objects.equals(state.intervalId(), requestedIntervalId)) {
        throw new ErrorException(ErrorCode.TIMER_INTERVAL_MISMATCH);
      }
      if (state.status() != Status.RUNNING && state.status() != Status.PAUSED) {
        throw new ErrorException(ErrorCode.INVALID_TIMER_STATE);
      }

      focusSettlementService.settle(guestId, now);

      // 중지는 완료 횟수를 유지한 채 같은 구간의 대기로 돌아간다.
      // 다시 시작할 집중은 최신 길이, 휴식은 현재 구간에 적용한 길이를 사용한다.
      TimerState ready = state.phase() == Phase.FOCUS
          ? taskService.readyFocus(guestId, state.completedFocusCount())
          : new TimerState(null, state.phase(), Status.READY, state.durationMs(),
              null, null, null, state.appliedDurations(), state.completedFocusCount());
      taskManager.cancelEndTask(guestId);
      return ready;
    }, updated -> {
      rejectExpiredAction(guestId, updated, intervalExpired.get());
      publisher.publishReady(guestId, updated);
    });
  }

  public TimerInfoResponse getTimerInfo(Long guestId) {
    var snapshot = getCurrentTimer(guestId, current -> {
      if (current.phase() == Phase.FOCUS && current.status() == Status.READY) {
        // 준비 화면의 집중 길이를 갱신할 때도 현재 주기의 완료 횟수를 유지한다.
        return taskService.readyFocus(guestId, current.completedFocusCount());
      }
      return current;
    });
    TimerState state = snapshot.state().orElseGet(() -> taskService.readyFocus(guestId, 0));

    // 구독 이후 조회하는 탭도 진행 중인 구간의 자동 전환 예고를 복원한다.
    return TimerInfoResponse.from(state, snapshot.serverNow(), taskService.nextFor(guestId, state));
  }

  public TimerSnapshot getCurrentTimer(Long guestId) {
    return getCurrentTimer(guestId, UnaryOperator.identity());
  }

  private TimerSnapshot getCurrentTimer(Long guestId, UnaryOperator<TimerState> refreshCurrent) {
    Instant now = taskService.checkSessionInactivity(guestId);
    AtomicBoolean finishedNow = new AtomicBoolean();

    var state = inMemoryTimerStore.updateIfPresent(guestId, current -> {
      if (!current.isDue(now)) {
        return refreshCurrent.apply(current);
      }

      // 예약이 여러 구간을 지나도록 늦었다면 마지막으로 확정된 상태의 예약과 통지만 처리한다.
      finishedNow.set(true);
      return completeExpiredIntervals(guestId, current, now);
    }, updated -> {
      if (finishedNow.get()) {
        taskService.onNaturalEndSaved(guestId, updated);
      }
    });
    return new TimerSnapshot(state, now);
  }

  private TimerState completeExpiredIntervals(Long guestId, TimerState state, Instant through) {
    while (state.isDue(through)) {
      // 다음 구간도 같은 게스트 락에서 저장해 이후 정산이 해당 구간을 기준으로 진행되게 한다.
      state = inMemoryTimerStore.updateIfPresent(guestId,
          due -> taskService.nextAfterNaturalEnd(guestId, due)).orElseThrow();
    }
    return state;
  }

  public void skip(Long guestId, UUID requestedIntervalId) {
    Instant now = taskService.checkSessionInactivity(guestId);
    AtomicBoolean intervalExpired = new AtomicBoolean();

    updateFromGuestRequest(guestId, current -> {
      TimerState state = current.orElseThrow(
          () -> new ErrorException(ErrorCode.TIMER_INTERVAL_MISMATCH));
      // 종료 시각에 도달했다면 기존 구간의 자연 종료를 먼저 저장한다.
      if (state.isDue(now)) {
        intervalExpired.set(true);
        return taskService.nextAfterNaturalEnd(guestId, state);
      }

      // 실행·일시정지 중에는 현재 구간 ID를 요구하고, 휴식 대기 중에는 ID 생략을 허용한다.
      if (!Objects.equals(state.intervalId(), requestedIntervalId)) {
        throw new ErrorException(ErrorCode.TIMER_INTERVAL_MISMATCH);
      }
      if (state.phase() == Phase.FOCUS && state.status() == Status.READY) {
        throw new ErrorException(ErrorCode.INVALID_TIMER_STATE);
      }

      focusSettlementService.settle(guestId, now);

      // 새 구간의 종료를 예약하면 같은 게스트의 이전 예약이 교체된다.
      TimerState running = taskService.nextAfterSkip(guestId, state, now);
      taskService.scheduleEndTask(guestId, running);
      return running;
    }, updated -> {
      // 상태를 저장한 뒤, 같은 게스트 락 안에서 확정된 전이를 한 번 통지한다.
      rejectExpiredAction(guestId, updated, intervalExpired.get());
      taskService.publishRunning(guestId, updated, updated.runningSince());
    });
  }

  private void updateFromGuestRequest(Long guestId, Function<Optional<TimerState>, TimerState> change,
      Consumer<TimerState> afterSave) {
    inMemoryTimerStore.update(guestId, current -> {
      // HTTP 인증 뒤 타이머 락을 기다리는 사이 전체 제한이 커밋됐을 수 있다.
      if (restrictions.isFullServiceRestricted(guestId)) {
        throw new ErrorException(ErrorCode.FULL_SERVICE_RESTRICTED);
      }
      return change.apply(current);
    }, afterSave);
  }

  private void rejectExpiredAction(Long guestId, TimerState next, boolean intervalExpired) {
    if (intervalExpired) {
      // 다음 구간을 저장하고 통지한 뒤, 이전 구간을 대상으로 온 조작에 409를 반환한다.
      taskService.onNaturalEndSaved(guestId, next);
      throw new ErrorException(ErrorCode.TIMER_INTERVAL_MISMATCH);
    }
  }

  public record TimerSnapshot(Optional<TimerState> state, Instant serverNow) {
  }

}
