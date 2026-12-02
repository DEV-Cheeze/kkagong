package kkagong.be.domain.guest.service;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.stream.Collectors;
import kkagong.be.domain.guest.dto.DailyFocusSaveSnapshot;
import kkagong.be.domain.guest.dto.FocusQueryJson;
import kkagong.be.domain.guest.entity.DailyFocus;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.repository.DailyFocusRepository;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class InMemoryVisitStore {

  private final DailyFocusRepository dailyFocusRepository;
  private final InMemoryTimerStore timerStore;
  private final ConcurrentMap<Long, Long> visitsByGuestId = new ConcurrentHashMap<>();
  private final ConcurrentMap<DailyFocusId, DailyFocusTotal> dailyFocusMsByKey =
      new ConcurrentHashMap<>();
  private final Set<DailyFocusId> pendingWrites = ConcurrentHashMap.newKeySet();
  private final ConcurrentHashMap<DailyFocusId, RetryState> retryFocusById = new ConcurrentHashMap<>();

  private final MeterRegistry meterRegistry;
  public Long findVisitByGuestId(Long guestId) {
    return visitsByGuestId.getOrDefault(guestId, 0L);
  }

  public Set<DailyFocusId> pendingWritesGuestIds() {
    return Set.copyOf(pendingWrites);
  }

  public List<DailyFocusId> findDueRetryIds(Instant now){
    return retryFocusById.entrySet()
        .stream()
        .filter(entry -> !entry.getValue().nextRetryAt().isAfter(now))
        .map(Map.Entry::getKey)
        .toList();
  }

  public Set<DailyFocusId> findAllRetryIds(){
    return new HashSet<>(retryFocusById.keySet());
  }

  public void removePendingWritesById(DailyFocusId dailyFocusId) {
    pendingWrites.remove(dailyFocusId);
  }

  public Long findDailyFocusByKey(DailyFocusId dailyFocusId) {
    return dailyFocusMsByKey.compute(dailyFocusId, (id, current) -> {
      if (current != null && current.persistedMs().isPresent()) {
        return current;
      }
      long dbTotalMs = dailyFocusRepository.findById(id).map(DailyFocus::getTotalFocusMs).orElse(0L);
      long unpersistedMs = current == null ? 0L : current.unpersistedMs();
      return new DailyFocusTotal(unpersistedMs, OptionalLong.of(dbTotalMs));
    }).totalMs();
  }

  void addSettledFocus(Long guestId, Map<LocalDate, Long> focusMsByDate) {
    Map<DailyFocusId, DailyFocusTotal> updatedTotals = new HashMap<>();
    long visitTotalMs = findVisitByGuestId(guestId);

    // 타이머 전환에서는 증가분만 기록한다. DB 기준값은 누적을 조회할 때 합친다.
    for (var entry : focusMsByDate.entrySet()) {
      DailyFocusId id = new DailyFocusId(guestId, entry.getKey());
      DailyFocusTotal total = dailyFocusMsByKey.getOrDefault(id, DailyFocusTotal.EMPTY);
      long addedMs = entry.getValue();
      updatedTotals.put(id, new DailyFocusTotal(Math.addExact(total.unpersistedMs(), addedMs),
          total.persistedMs()));
      visitTotalMs = Math.addExact(visitTotalMs, addedMs);
    }

    dailyFocusMsByKey.putAll(updatedTotals);
    visitsByGuestId.put(guestId, visitTotalMs);
    pendingWrites.addAll(updatedTotals.keySet());
  }

  public Optional<DailyFocusSaveSnapshot> selectPersistItems(DailyFocusId dailyFocusId){
    var dailyFocus = dailyFocusMsByKey.get(dailyFocusId);
    if(dailyFocus == null || dailyFocus.unpersistedMs == 0){
      pendingWrites.remove(dailyFocusId);
      return Optional.empty();
    }

    long oldUnpersistedMs = dailyFocus.unpersistedMs();
    long totalMsToSave = findDailyFocusByKey(dailyFocusId);

    FocusQueryJson queryRow = new FocusQueryJson(dailyFocusId.getGuestId(), dailyFocusId.getFocusDate(), totalMsToSave);

    return Optional.of(new DailyFocusSaveSnapshot(dailyFocusId ,queryRow, oldUnpersistedMs));
  }

  public void applyChangesToMemory(List<DailyFocusSaveSnapshot> dailyFocusSaveSnapshots) {
    for(var snapshot : dailyFocusSaveSnapshots){
      var id = snapshot.id();
      timerStore.readLocked(id.getGuestId(), ignored -> {
        var latestDailyFocus = dailyFocusMsByKey.get(snapshot.id());
        if(latestDailyFocus == null){
          return null;
        }

        long remainingMs = Math.max(0L, latestDailyFocus.unpersistedMs() - snapshot.oldUnpersistedMs());

        dailyFocusMsByKey.put(snapshot.id(),
            new DailyFocusTotal(remainingMs, OptionalLong.of(snapshot.queryRow().totalMs())));

        if(remainingMs == 0L) {
          pendingWrites.remove(snapshot.id());
        }
        return null;
      });
    }
  }

  public void recordRetryableFailure(
      DailyFocusId dailyFocusId, Instant failedAt, OptionalLong attemptedUnpersistedMs) {
    RetryState state = retryFocusById.compute(dailyFocusId, (id, current) ->
        current == null
            ? RetryState.create(failedAt)
            : current.afterRetryFailure(failedAt));

    if (state.attempts() < 10) {
      return;
    }

    stopPendingFocusSave(dailyFocusId, attemptedUnpersistedMs);
    meterRegistry.counter("focus.persistence.retry.exhausted").increment();
    log.warn("집중시간 저장 재시도 한도 소진 guestId={} focusDate={} attempts={}",
        dailyFocusId.getGuestId(), dailyFocusId.getFocusDate(), state.attempts());
  }

  public void recordNonRetryableFailure(
      DailyFocusId dailyFocusId, OptionalLong attemptedUnpersistedMs) {
    stopPendingFocusSave(dailyFocusId, attemptedUnpersistedMs);
    meterRegistry.counter("focus.persistence.failure.non_retryable").increment();
    log.warn("집중시간 저장 대기 종료 guestId={} focusDate={} reason=non_retryable",
        dailyFocusId.getGuestId(), dailyFocusId.getFocusDate());
  }

  private void stopPendingFocusSave(DailyFocusId dailyFocusId, OptionalLong attemptedUnpersistedMs) {
    timerStore.readLocked(dailyFocusId.getGuestId(), ignored -> {
      long latestUnpersistedMs =
          dailyFocusMsByKey.getOrDefault(dailyFocusId, DailyFocusTotal.EMPTY).unpersistedMs();
      // 청크 저장 중 추가로 정산된 시간이 있으면 다음 정기 배치 대상으로 남긴다.
      if (attemptedUnpersistedMs.isEmpty()
          || latestUnpersistedMs <= attemptedUnpersistedMs.getAsLong()) {
        pendingWrites.remove(dailyFocusId);
      }
      retryFocusById.remove(dailyFocusId);
      return null;
    });
  }

  public void clearRetryableFailure(DailyFocusId dailyFocusId) {
    retryFocusById.remove(dailyFocusId);
  }


  private record DailyFocusTotal(long unpersistedMs, OptionalLong persistedMs) {
    private static final DailyFocusTotal EMPTY = new DailyFocusTotal(0L, OptionalLong.empty());

    long totalMs() {
      return Math.addExact(persistedMs.orElseThrow(), unpersistedMs);
    }
  }

  private record RetryState(int attempts, Instant nextRetryAt){

    public static RetryState create(Instant failedAt){
      return new RetryState(0, failedAt.plus(Duration.ofMinutes(1)));
    }

    RetryState afterRetryFailure(Instant now) {
      int nextAttempts = attempts + 1;
      long delayMinutes = Math.min(1L << nextAttempts, 10L);
      return new RetryState(nextAttempts, now.plus(Duration.ofMinutes(delayMinutes)));
    }

  }

}
