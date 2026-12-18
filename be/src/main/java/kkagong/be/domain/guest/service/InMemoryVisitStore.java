package kkagong.be.domain.guest.service;

import static kkagong.be.domain.guest.service.FocusSettlementService.FOCUS_ZONE;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.LongPredicate;
import java.util.stream.Collectors;
import kkagong.be.domain.guest.dto.DailyFocusSaveSnapshot;
import kkagong.be.domain.guest.dto.FocusQueryJson;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.repository.DailyFocusRepository;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class InMemoryVisitStore {

  private static final int MAX_PENDING_WRITES = 1_000;

  private final DailyFocusRepository dailyFocusRepository;
  private final InMemoryTimerStore timerStore;
  private final ConcurrentMap<Long, Long> visitsByGuestId = new ConcurrentHashMap<>();
  private final ConcurrentMap<Long, Instant> visitStartedAtByGuestId = new ConcurrentHashMap<>();
  private final ConcurrentMap<DailyFocusId, DailyFocusTotal> dailyFocusMsByKey =
      new ConcurrentHashMap<>();
  private final ConcurrentMap<Long, Long> focusPersistenceVersionByGuestId = new ConcurrentHashMap<>();
  private final ConcurrentMap<Long, LocalDate> focusLossDateByGuestId = new ConcurrentHashMap<>();
  private final LinkedHashMap<DailyFocusId, Instant> pendingWrites = new LinkedHashMap<>();
  private final ConcurrentHashMap<DailyFocusId, RetryState> retryFocusById = new ConcurrentHashMap<>();

  private final Object pendingWritesLock = new Object();

  private final MeterRegistry meterRegistry;
  private final Clock clock;

  int pendingWriteCount() {
    synchronized (pendingWritesLock) {
      return pendingWrites.size();
    }
  }

  Optional<Instant> oldestPendingSince() {
    synchronized (pendingWritesLock) {
      var oldest = pendingWrites.firstEntry();
      return oldest == null ? Optional.empty() : Optional.of(oldest.getValue());
    }
  }

  public Long findVisitByGuestId(Long guestId) {
    return visitsByGuestId.getOrDefault(guestId, 0L);
  }

  void startVisitIfAbsent(Long guestId, Instant startedAt) {
    // 같은 쿠키의 여러 탭과 모드 전환은 최초 방문 시각을 공유한다.
    visitStartedAtByGuestId.putIfAbsent(guestId, startedAt);
  }

  boolean startVisitIfGuestExists(Long guestId, Instant startedAt, LongPredicate guestExists) {
    // 삭제 정리도 같은 키를 제거하므로 DB 재확인과 방문 기록을 키 하나의 연산으로 묶는다.
    return visitStartedAtByGuestId.compute(guestId, (id, currentStart) -> {
      if (!guestExists.test(id)) {
        return null;
      }
      return currentStart == null ? startedAt : currentStart;
    }) != null;
  }

  Instant findVisitStartedAt(Long guestId) {
    return visitStartedAtByGuestId.get(guestId);
  }

  void endVisit(long guestId) {
    // 방문 조회·정산과 같은 게스트 타이머 락에서 방문 누적과 시작 시각을 함께 지운다.
    timerStore.readLocked(guestId, ignored -> {
      visitsByGuestId.remove(guestId);
      visitStartedAtByGuestId.remove(guestId);
      return null;
    });
  }

  void clearGuestData(long guestId) {
    // 호출자가 게스트 타이머 락을 보유한 동안 방문과 날짜별 집중 자료를 함께 지운다.
    visitsByGuestId.remove(guestId);
    visitStartedAtByGuestId.remove(guestId);
    dailyFocusMsByKey.keySet().removeIf(id -> id.getGuestId() == guestId);
    focusPersistenceVersionByGuestId.remove(guestId);
    focusLossDateByGuestId.remove(guestId);
    retryFocusById.keySet().removeIf(id -> id.getGuestId() == guestId);
    synchronized (pendingWritesLock) {
      pendingWrites.keySet().removeIf(id -> id.getGuestId() == guestId);
    }
  }

  boolean hasDiscardedFocus(DailyFocusId id) {
    return id.getFocusDate().equals(focusLossDateByGuestId.get(id.getGuestId()));
  }

  void clearPersistedFocusBeforeToday() {
    LocalDate today = currentFocusDate();
    dailyFocusMsByKey.forEach((id, total) -> {
      if (!id.getFocusDate().isBefore(today) || total.unpersistedMs() != 0L
          || total.persistedMs().isEmpty()) {
        return;
      }

      timerStore.runWithExistingLock(id.getGuestId(), () -> {
        synchronized (pendingWritesLock) {
          if (pendingWrites.containsKey(id)) {
            return;
          }
        }
        if (!retryFocusById.containsKey(id)) {
          // 후보로 읽은 저장 완료 값과 현재 값이 같은 경우에만 제거한다.
          dailyFocusMsByKey.remove(id, total);
        }
      });
    });
  }

  void clearExpiredFocusLossNotices() {
    LocalDate today = currentFocusDate();
    focusLossDateByGuestId.values().removeIf(date -> date.isBefore(today));
  }

  public Set<DailyFocusId> pendingWritesGuestIds() {
    synchronized (pendingWritesLock) {
      return Set.copyOf(pendingWrites.keySet());
    }
  }

  public long focusPersistenceVersion(long guestId) {
    return focusPersistenceVersionByGuestId.getOrDefault(guestId, 0L);
  }

  long mergePendingFocus(DailyFocusId id, long savedMs) {
    DailyFocusTotal cached = dailyFocusMsByKey.get(id);
    if (cached == null || cached.unpersistedMs() == 0L) {
      return savedMs;
    }
    // DB 커밋 뒤 메모리 반영 전이라면 이미 DB에 포함된 정산분을 다시 더하지 않는다.
    long baselineMs = cached.persistedMs().orElse(savedMs);
    return Math.max(savedMs, Math.addExact(baselineMs, cached.unpersistedMs()));
  }

  public Map<LocalDate, PendingDailyFocus> snapshotPendingFocus(long guestId) {
    Map<LocalDate, PendingDailyFocus> snapshot = new HashMap<>();
    // 정산·저장 결과 반영과 같은 게스트 락에서 미저장분과 재시도 여부를 읽는다.
    timerStore.runWithExistingLock(guestId, () -> {
      List<DailyFocusId> pendingIds;
      synchronized (pendingWritesLock) {
        // 공유 대기 목록의 락은 이 게스트의 날짜 키를 복사하는 동안만 잡는다.
        pendingIds = pendingWrites.keySet().stream()
            .filter(id -> id.getGuestId() == guestId)
            .toList();
      }
      for (DailyFocusId id : pendingIds) {
        var total = dailyFocusMsByKey.get(id);
        if (total != null && total.unpersistedMs() > 0L) {
          snapshot.put(id.getFocusDate(), new PendingDailyFocus(total.persistedMs(),
              total.unpersistedMs(), retryFocusById.containsKey(id)));
        }
      }
    });
    return Map.copyOf(snapshot);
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
    synchronized (pendingWritesLock) {
      pendingWrites.remove(dailyFocusId);
    }
  }

  public Long findDailyFocusByKey(DailyFocusId dailyFocusId) {
    DailyFocusTotal total = loadDailyFocus(dailyFocusId);
    if (total == null) {
      throw new ErrorException(ErrorCode.UNAUTHORIZED);
    }
    return total.totalMs();
  }

  private DailyFocusTotal loadDailyFocus(DailyFocusId dailyFocusId) {
    return dailyFocusMsByKey.compute(dailyFocusId, (id, current) -> {
      if (current != null && current.persistedMs().isPresent()) {
        return current;
      }
      // 유효한 게스트의 무기록은 0으로 읽고, 삭제된 게스트는 캐시에서 제외한다.
      long unpersistedMs = current == null ? 0L : current.unpersistedMs();
      return dailyFocusRepository.findTotalMsForGuest(id.getGuestId(), id.getFocusDate())
          .map(dbTotalMs -> new DailyFocusTotal(unpersistedMs, OptionalLong.of(dbTotalMs)))
          .orElse(null);
    });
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

    saveAllPendingWrites(updatedTotals.keySet());
  }

  public Optional<DailyFocusSaveSnapshot> selectPersistItems(DailyFocusId dailyFocusId){
    var dailyFocus = dailyFocusMsByKey.get(dailyFocusId);
    if(dailyFocus == null || dailyFocus.unpersistedMs == 0){
      removePendingWritesById(dailyFocusId);
      return Optional.empty();
    }

    DailyFocusTotal loaded = loadDailyFocus(dailyFocusId);
    if (loaded == null) {
      discardFocusForMissingGuest(dailyFocusId);
      return Optional.empty();
    }

    FocusQueryJson queryRow = new FocusQueryJson(dailyFocusId.getGuestId(), dailyFocusId.getFocusDate(), loaded.totalMs());

    return Optional.of(new DailyFocusSaveSnapshot(dailyFocusId, queryRow, loaded.unpersistedMs()));
  }

  public void applyChangesToMemory(List<DailyFocusSaveSnapshot> dailyFocusSaveSnapshots) {
    for(var snapshot : dailyFocusSaveSnapshots){
      var id = snapshot.id();
      timerStore.runWithExistingLock(id.getGuestId(), () -> {
        var latestDailyFocus = dailyFocusMsByKey.get(snapshot.id());
        if(latestDailyFocus == null){
          return;
        }

        long remainingMs = Math.max(0L, latestDailyFocus.unpersistedMs() - snapshot.oldUnpersistedMs());

        dailyFocusMsByKey.put(snapshot.id(),
            new DailyFocusTotal(remainingMs, OptionalLong.of(snapshot.queryRow().totalMs())));

        if(remainingMs == 0L) {
          removePendingWritesById(snapshot.id());
        }
        // 미저장분과 대기 목록까지 반영한 뒤, 상세 조회에서 비교할 버전을 올린다.
        focusPersistenceVersionByGuestId.merge(id.getGuestId(), 1L, Long::sum);
      });
    }
  }

  public void recordRetryableFailure(
      DailyFocusId dailyFocusId, Instant failedAt, OptionalLong attemptedUnpersistedMs) {
    timerStore.runWithExistingLock(dailyFocusId.getGuestId(), () -> {
      // 삭제 뒤 늦게 도착한 청크 실패는 원본 미저장분이 없으므로 재시도 키를 다시 만들지 않는다.
      DailyFocusTotal latest = dailyFocusMsByKey.get(dailyFocusId);
      if (latest == null || latest.unpersistedMs() == 0L) {
        return;
      }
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
    });
  }

  public void recordNonRetryableFailure(
      DailyFocusId dailyFocusId, OptionalLong attemptedUnpersistedMs) {
    stopPendingFocusSave(dailyFocusId, attemptedUnpersistedMs);
    meterRegistry.counter("focus.persistence.failure.non_retryable").increment();
    log.warn("집중시간 저장 대기 종료 guestId={} focusDate={} reason=non_retryable",
        dailyFocusId.getGuestId(), dailyFocusId.getFocusDate());
  }

  public void clearRetryableFailure(DailyFocusId dailyFocusId) {
    retryFocusById.remove(dailyFocusId);
  }

  void discardFocusForMissingGuest(DailyFocusId dailyFocusId) {
    timerStore.runWithExistingLock(dailyFocusId.getGuestId(), () -> {
      removePendingWritesById(dailyFocusId);
      clearRetryableFailure(dailyFocusId);
      dailyFocusMsByKey.remove(dailyFocusId);
    });
  }

  private void saveAllPendingWrites(Collection<DailyFocusId> ids) {
    synchronized (pendingWritesLock) {
      Instant pendingSince = Instant.ofEpochMilli(meterRegistry.config().clock().wallTime());
      for (DailyFocusId id : ids) {
        pendingWrites.putIfAbsent(id, pendingSince);
      }
    }
  }

  void trimPendingWrites() {
    while (true) {
      DailyFocusId oldestId;
      synchronized (pendingWritesLock) {
        if (pendingWrites.size() <= MAX_PENDING_WRITES) {
          return;
        }
        oldestId = pendingWrites.firstEntry().getKey();
      }

      // 대기 맵 락을 먼저 풀어 두 락을 항상 게스트 락 → 대기 맵 락 순서로 잡는다.
      Long discardedMs = timerStore.readLocked(oldestId.getGuestId(), ignored -> {
        synchronized (pendingWritesLock) {
          if (pendingWrites.size() <= MAX_PENDING_WRITES
              || !oldestId.equals(pendingWrites.firstEntry().getKey())) {
            return null;
          }
          pendingWrites.pollFirstEntry();
        }
        // 같은 게스트의 다음 정산은 정리가 끝난 뒤 새 대기 항목으로 등록된다.
        retryFocusById.remove(oldestId);
        return discardUnsavedFocus(oldestId);
      });

      if (discardedMs != null) {
        meterRegistry.counter("focus.persistence.buffer.evicted").increment();
        log.warn("집중시간 미저장 버퍼 초과 guestId={} focusDate={} discardedMs={}",
            oldestId.getGuestId(), oldestId.getFocusDate(), discardedMs);
      }
    }
  }

  private void stopPendingFocusSave(DailyFocusId dailyFocusId, OptionalLong attemptedUnpersistedMs) {
    timerStore.runWithExistingLock(dailyFocusId.getGuestId(), () -> {
      long latestUnpersistedMs =
          dailyFocusMsByKey.getOrDefault(dailyFocusId, DailyFocusTotal.EMPTY).unpersistedMs();
      // 청크 저장 중 추가로 정산된 시간이 있으면 다음 정기 배치 대상으로 남긴다.
      if (attemptedUnpersistedMs.isEmpty()
          || latestUnpersistedMs <= attemptedUnpersistedMs.getAsLong()) {
        removePendingWritesById(dailyFocusId);
        discardUnsavedFocus(dailyFocusId);
      }
      retryFocusById.remove(dailyFocusId);
    });
  }

  private long discardUnsavedFocus(DailyFocusId id) {
    DailyFocusTotal discarded = dailyFocusMsByKey.remove(id);
    long discardedMs = discarded == null ? 0L : discarded.unpersistedMs();
    // 게스트 락 안에서 실제로 제거된 오늘의 미저장분만 누락 표시로 남긴다.
    if (discardedMs > 0L && id.getFocusDate().equals(currentFocusDate())) {
      focusLossDateByGuestId.put(id.getGuestId(), id.getFocusDate());
    }
    return discardedMs;
  }

  private LocalDate currentFocusDate() {
    return LocalDate.ofInstant(clock.instant(), FOCUS_ZONE);
  }

  public record PendingDailyFocus(OptionalLong persistedMs, long unpersistedMs, boolean retryPending) {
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
