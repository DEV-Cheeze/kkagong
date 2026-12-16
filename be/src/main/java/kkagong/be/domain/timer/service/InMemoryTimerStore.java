package kkagong.be.domain.timer.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.entity.TimerState.Phase;
import kkagong.be.domain.timer.entity.TimerState.Status;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class InMemoryTimerStore {

  private final Clock clock;
  private final ConcurrentMap<Long, GuestTimer> timers = new ConcurrentHashMap<>();
  private final Set<Long> runningFocusGuests = ConcurrentHashMap.newKeySet();
  private final ConcurrentMap<Long, Instant> recoveryDeadlineByGuestId = new ConcurrentHashMap<>();

  public Optional<TimerState> find(Long guestId) { // 현재 메모리에 실행된 사용자 타이머 찾기
    GuestTimer timer = timers.get(guestId);
    if (timer == null) {
      return Optional.empty();
    }
    if (recoveryDeadlineByGuestId.containsKey(guestId)) {
      timer.lock.lock();
      try {
        discardExpiredRecovery(guestId, timer);
      } finally {
        timer.lock.unlock();
      }
    }
    return Optional.ofNullable(timer.state);
  }

  public Set<Long> runningFocusGuestIds() {
    return Set.copyOf(runningFocusGuests);
  }

  public Optional<Instant> earliestUnsettledFocusAt() {
    // 종료 처리가 늦은 휴식도 예정 종료 시각부터 집중으로 자동 전환할 수 있다.
    return timers.values().stream()
        .map(timer -> timer.state)
        .filter(state -> state != null && state.status() == Status.RUNNING)
        .map(state -> state.phase() == Phase.FOCUS
            ? Objects.requireNonNullElse(state.lastSettledAt(), state.runningSince())
            : state.endsAt())
        .min(Instant::compareTo);
  }

  public long runningTimerCount() {
    return timers.values().stream()
        .map(timer -> timer.state)
        .filter(state -> state != null && state.status() == Status.RUNNING)
        .count();
  }

  public void clearGuest(long guestId, Runnable clearRelatedState) {
    withGuestTimer(guestId, timer -> {
      // 기존 게스트 락을 공유하면서 실행·보관 상태를 없애 늦게 도착한 종료 작업을 무효화한다.
      timer.state = null;
      runningFocusGuests.remove(guestId);
      recoveryDeadlineByGuestId.remove(guestId);
      try {
        clearRelatedState.run();
      } finally {
        timers.remove(guestId, timer);
      }
      return null;
    });
  }

  public TimerState update(Long guestId, Function<Optional<TimerState>, TimerState> change) { // 사용자 타이머 업데이트
    return update(guestId, change, state -> {});
  }

  public TimerState update(Long guestId, Function<Optional<TimerState>, TimerState> change,
      Consumer<TimerState> afterSave) {
    return withGuestTimer(guestId, timer -> {
      // 정기 검사 전의 조작도 마감이 지난 구간을 재개할 수 없게 먼저 만료를 확인한다.
      discardExpiredRecovery(guestId, timer);
      TimerState next = change.apply(Optional.ofNullable(timer.state));
      return saveAndNotify(guestId, timer, next, afterSave);
    });
  }

  public <T> T readLocked(Long guestId, Function<Optional<TimerState>, T> change) {
    return withGuestTimer(guestId, timer -> {
      discardExpiredRecovery(guestId, timer);
      return change.apply(Optional.ofNullable(timer.state));
    });
  }

  public void runWithExistingLock(long guestId, Runnable action) {
    // 이미 정리된 게스트의 늦은 저장 결과가 락 항목을 다시 만들지 않는다.
    withExistingGuestTimer(guestId, timer -> {
      action.run();
      return null;
    });
  }

  public Runnable lockForCommit(long guestId) {
    // 커밋 전후 콜백은 서로 다른 메서드이므로 같은 재진입 락을 획득하고 해제 콜백을 돌려준다.
    return lockCurrentGuestTimer(guestId).lock::unlock;
  }

  private GuestTimer lockCurrentGuestTimer(Long guestId) {
    // 락을 기다리는 동안 삭제가 끝났다면 현재 맵에 남아 있는 락을 찾아 다시 실행한다.
    while (true) {
      GuestTimer timer = timers.computeIfAbsent(guestId, id -> new GuestTimer());
      timer.lock.lock();
      if (timers.get(guestId) == timer) {
        return timer;
      }
      timer.lock.unlock();
    }
  }

  private <T> T withGuestTimer(Long guestId, Function<GuestTimer, T> action) {
    GuestTimer timer = lockCurrentGuestTimer(guestId);
    try {
      return action.apply(timer);
    } finally {
      timer.lock.unlock();
    }
  }

  private <T> Optional<T> withExistingGuestTimer(Long guestId, Function<GuestTimer, T> action) {
    GuestTimer timer = timers.get(guestId);
    if (timer == null) {
      return Optional.empty();
    }
    timer.lock.lock();
    try {
      return timers.get(guestId) == timer ? Optional.ofNullable(action.apply(timer)) : Optional.empty();
    } finally {
      timer.lock.unlock();
    }
  }

  public Optional<TimerState> updateIfPresent(Long guestId, UnaryOperator<TimerState> change) {
    return updateIfPresent(guestId, change, state -> {});
  }

  public Optional<TimerState> updateIfPresent(Long guestId, UnaryOperator<TimerState> change,
      Consumer<TimerState> afterSave) {
    // 조회나 종료 예약은 이미 있는 게스트 타이머만 갱신한다.
    return withExistingGuestTimer(guestId, timer -> {
      discardExpiredRecovery(guestId, timer);
      return Optional.ofNullable(timer.state)
          .map(current -> saveAndNotify(guestId, timer, change.apply(current), afterSave))
          .orElse(null);
    });
  }

  void retainForRecovery(Long guestId, Instant deadline) {
    // 단절 처리가 타이머 상태를 저장한 직후, 같은 게스트 락 안에서 보관 기한을 등록한다.
    recoveryDeadlineByGuestId.put(guestId, deadline);
  }

  void recoverOnReconnect(Long guestId) {
    withExistingGuestTimer(guestId, timer -> {
      // 마감 전에는 남은 시간을 유지하고, 마감 시각부터는 이전 구간을 삭제한다.
      discardExpiredRecovery(guestId, timer);
      recoveryDeadlineByGuestId.remove(guestId);
      return null;
    });
  }

  @Scheduled(fixedDelay = 60_000, scheduler = "stompHeartbeatTaskScheduler")
  public void expireRecoveries() {
    if (recoveryDeadlineByGuestId.isEmpty()) {
      return;
    }
    Instant now = clock.instant();
    recoveryDeadlineByGuestId.forEach((guestId, deadline) -> {
      if (!now.isBefore(deadline)) {
        withExistingGuestTimer(guestId, timer -> {
          // 검사 도중 복구되거나 새 보관 기한이 생겼을 수 있으므로 현재 기한을 다시 읽는다.
          discardExpiredRecovery(guestId, timer);
          return null;
        });
      }
    });
  }

  private void discardExpiredRecovery(Long guestId, GuestTimer timer) {
    Instant deadline = recoveryDeadlineByGuestId.get(guestId);
    if (deadline == null || timers.get(guestId) != timer || clock.instant().isBefore(deadline)) {
      return;
    }

    // 이전 구간만 삭제한다. 다음 조회와 시작은 타이머가 처음인 경우와 같은 준비 상태를 사용한다.
    timer.state = null;
    runningFocusGuests.remove(guestId);
    recoveryDeadlineByGuestId.remove(guestId);
  }

  private TimerState saveAndNotify(Long guestId, GuestTimer timer, TimerState next,
      Consumer<TimerState> afterSave) {
    // 상태부터 반영하고, 같은 락 안에서 후속 발행을 호출해 다음 변경이 앞서지 못하게 한다.
    timer.state = Objects.requireNonNull(next);
    if (next.status() == Status.RUNNING) {
      // 사용자가 시작하거나 재개한 구간은 이전 단절의 보관 기한에서 벗어난다.
      recoveryDeadlineByGuestId.remove(guestId);
    }
    if (next.phase() == Phase.FOCUS && next.status() == Status.RUNNING) {
      runningFocusGuests.add(guestId);
    } else {
      runningFocusGuests.remove(guestId);
    }
    afterSave.accept(next);
    return next;
  }

  private static class GuestTimer {
    private final ReentrantLock lock = new ReentrantLock();

    // 보관 기한이 없으면 find()에서 락 없이 저장된 최신 상태를 읽는다.
    private volatile TimerState state;
  }

}
