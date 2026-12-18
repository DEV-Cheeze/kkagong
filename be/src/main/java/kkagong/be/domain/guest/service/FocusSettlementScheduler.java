package kkagong.be.domain.guest.service;

import static kkagong.be.domain.guest.service.FocusSettlementService.FOCUS_ZONE;

import io.micrometer.core.instrument.MeterRegistry;
import java.sql.SQLException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTimeoutException;
import java.sql.SQLTransientException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import kkagong.be.domain.admin.service.DailyFocusStatisticsService;
import kkagong.be.domain.guest.dto.DailyFocusSaveSnapshot;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;

@Slf4j
@Component
@RequiredArgsConstructor
public class FocusSettlementScheduler {

  private static final long INTERVAL_MS = 60_000L;
  private static final long RETRY_INTERVAL_MS = 60_000L;
  private static final long PERSIST_INTERVAL_MS = 3_600_000L;
  private static final int PERSIST_CHUNK_SIZE = 100;
  private static final String BATCH_DURATION_METRIC = "focus.persistence.batch.duration";
  private static final BooleanSupplier WITHOUT_DEADLINE = () -> true;
  private static final Set<String> RETRYABLE_SQL_STATES = Set.of(
      "08000", "08001", "08003", "08006", "08007",
      "40001", "40003", "40P01", "55P03",
      "53300", "57P01", "57P02", "57P03", "57P05");

  private final InMemoryTimerStore timerStore;
  private final InMemoryVisitStore visitStore;
  private final FocusSettlementService focusSettlementService;
  private final Clock clock;
  private final ChunkWriter chunkWriter;
  private final MeterRegistry meterRegistry;
  private final GuestStompSessionRegistry sessionRegistry;
  private final DailyFocusStatisticsService focusStatistics;

  private final ReentrantLock persistenceLock = new ReentrantLock(); //재진입 가능 락 걸기

  @Scheduled(fixedRate = INTERVAL_MS, initialDelay = INTERVAL_MS,
      scheduler = "focusSettlementTaskScheduler")
  public void settleRunningFocus() {
    settleRunningFocus(clock.instant(), WITHOUT_DEADLINE);
  }

  private void settleRunningFocus(Instant at, BooleanSupplier hasTimeLeft) {
    for (Long guestId : timerStore.runningFocusGuestIds()) {
      if (!hasTimeLeft.getAsBoolean()) {
        break;
      }
      try {
        // 무응답 검사보다 정산이 먼저 실행돼도 실제 단절 시각까지만 집중시간을 더한다.
        sessionRegistry.expireInactiveSessions(guestId, at);
        // 스냅샷을 만든 뒤 상태가 바뀌었는지는 settle()이 게스트 락 안에서 다시 확인한다.
        focusSettlementService.settle(guestId, at);
      } catch (RuntimeException exception) {
        log.warn("집중시간 정산 실패 guestId={}", guestId, exception);
      }
    }
  }

  @Scheduled(fixedRate = PERSIST_INTERVAL_MS, initialDelay = PERSIST_INTERVAL_MS,
      scheduler = "focusPersistenceTaskScheduler")
  public void persistPendingFocus() {
    if(!persistenceLock.tryLock()) {
      return;
    }

    try {
      meterRegistry.timer(BATCH_DURATION_METRIC, "kind", "regular").record(() -> {
        Set<DailyFocusId> retryIds = visitStore.findAllRetryIds();
        List<DailyFocusSaveSnapshot> snapshots = getSnapshots(visitStore.pendingWritesGuestIds()
            .stream()
            .filter(v -> !retryIds.contains(v))
            .toList(), WITHOUT_DEADLINE);
        persistChunks(snapshots, WITHOUT_DEADLINE);
        visitStore.clearPersistedFocusBeforeToday();
        // 정기 저장 결과를 반영한 뒤에도 상한을 넘는 미저장분만 정리한다.
        visitStore.trimPendingWrites();
        visitStore.clearExpiredFocusLossNotices();
      });
      finalizeDailyStatistics();
    } finally {
      persistenceLock.unlock();
    }
  }

  @Scheduled(fixedDelay = RETRY_INTERVAL_MS, scheduler = "focusPersistenceTaskScheduler")
  public void retryPendingFocus() {
    if(!persistenceLock.tryLock()) {
      return;
    }
    try {
      boolean attemptedRetry = meterRegistry.timer(BATCH_DURATION_METRIC, "kind", "retry").record(() -> {
        List<DailyFocusId> dueIds = visitStore.findDueRetryIds(clock.instant());
        List<DailyFocusSaveSnapshot> snapshots = getSnapshots(dueIds, WITHOUT_DEADLINE);
        persistChunks(snapshots, WITHOUT_DEADLINE);
        return !dueIds.isEmpty();
      });
      if (attemptedRetry) {
        finalizeDailyStatistics();
      }
    } finally {
      persistenceLock.unlock();
    }
    // dueIds의 최신 누적값으로 스냅샷을 만들고 청크별로 저장
  }

  private void finalizeDailyStatistics() {
    Instant now = clock.instant();
    LocalDate today = LocalDate.ofInstant(now, FOCUS_ZONE);

    // 실행 중인 구간에서 아직 정산될 수 있는 날짜부터는 마감을 보류한다.
    LocalDate readyBefore = timerStore.earliestUnsettledFocusAt()
        .map(unsettledAt -> LocalDate.ofInstant(unsettledAt, FOCUS_ZONE))
        .filter(date -> date.isBefore(today))
        .orElse(today);

    // 저장 락 안에서 청크 커밋 결과를 반영한 뒤에도 대기 중인 날짜를 제외한다.
    Set<LocalDate> pendingDates = Stream.concat(visitStore.pendingWritesGuestIds().stream(),
            visitStore.findAllRetryIds().stream())
        .map(DailyFocusId::getFocusDate)
        .collect(Collectors.toSet());
    try {
      focusStatistics.finalizePastDays(now, readyBefore, pendingDates);
    } catch (DataAccessException | TransactionException exception) {
      log.warn("일별 집중 통계 마감 실패 readyBefore={}", readyBefore, exception);
    }
  }

  public void flushOnShutdown() throws InterruptedException {
    flushOnShutdown(System::nanoTime);
  }

  void flushOnShutdown(LongSupplier nanoTime) throws InterruptedException {
    long deadline = nanoTime.getAsLong() + TimeUnit.SECONDS.toNanos(10);
    BooleanSupplier hasTimeLeft = () -> deadline - nanoTime.getAsLong() > 0;

    long lockWaitNanos = Math.min(
        TimeUnit.SECONDS.toNanos(5), deadline - nanoTime.getAsLong());

    if (lockWaitNanos <= 0
        || !persistenceLock.tryLock(lockWaitNanos, TimeUnit.NANOSECONDS)) {
      log.warn("종료 저장 건너뜀. 저장 락 대기 시간 초과");
      return;
    }

    try {
      settleRunningFocus(clock.instant(), hasTimeLeft);
      var snapshots = getSnapshots(visitStore.pendingWritesGuestIds(), hasTimeLeft);
      persistChunks(snapshots, hasTimeLeft);

      if (!hasTimeLeft.getAsBoolean()) {
        log.warn("종료 저장 시간 예산 소진");
      }
    } finally {
      persistenceLock.unlock();
    }
  }

  private List<DailyFocusSaveSnapshot> getSnapshots(
      Collection<DailyFocusId> ids, BooleanSupplier hasTimeLeft) {

    List<DailyFocusSaveSnapshot> snapshots = new ArrayList<>();
    for(DailyFocusId id : ids) {
      if (!hasTimeLeft.getAsBoolean()) {
        break;
      }
      //변경 대상 일괄 검색
      timerStore.runWithExistingLock(id.getGuestId(), () -> {
        // 게스트 락을 기다리는 중에 마감이 지났다면 DB 조회를 시작하지 않는다.
        if (!hasTimeLeft.getAsBoolean()) {
          return;
        }
        try {
          visitStore.selectPersistItems(id).ifPresentOrElse(snapshots::add, () -> visitStore.clearRetryableFailure(id));
        } catch (DataAccessException | TransactionException ex) {
          log.warn("집중시간 DB 기준값 조회 실패 id={}", id, ex);
          recordPersistenceFailure(id, clock.instant(), OptionalLong.empty(), isRetryable(ex));
        }
      });
    }

    return snapshots;
  }

  private void persistChunks(
      List<DailyFocusSaveSnapshot> snapshots, BooleanSupplier hasTimeLeft) {
    for(int start = 0; start < snapshots.size(); start += PERSIST_CHUNK_SIZE) {
      if (!hasTimeLeft.getAsBoolean()) {
        break;
      }
      int end = Math.min(start + PERSIST_CHUNK_SIZE, snapshots.size());
      var chunk = snapshots.subList(start, end);

      List<DailyFocusSaveSnapshot> saved;
      try {
        saved = chunkWriter.saveChunk(chunk).orElseGet(List::of);
      } catch (DataAccessException | TransactionException ex) {
        Instant now = clock.instant();
        log.warn("집중시간 청크 저장 실패 start={}, end={}", start, end, ex);
        boolean retryable = isRetryable(ex);
        chunk.forEach(snapshot -> recordPersistenceFailure(snapshot.id(), now,
            OptionalLong.of(snapshot.oldUnpersistedMs()), retryable));
        continue;
      }

      //변경사항 메모리에 다시 적재 (락 필요)
      visitStore.applyChangesToMemory(saved);
      //락 해제
      //재시도도 저장되었다면 재시도 목록에서 지우기
      saved.forEach(v -> visitStore.clearRetryableFailure(v.id()));
      //적재 이후 chunk에는 있는데 saved에 없는 id들을 pendingWrites에서 없애기
      Set<DailyFocusId> savedToSetId = saved.stream().map(DailyFocusSaveSnapshot::id).collect(Collectors.toSet());
      List<DailyFocusId> chunkToSetId = chunk.stream().map(DailyFocusSaveSnapshot::id).toList();

      clearPendingFocusSave(savedToSetId, chunkToSetId);
    }
  }

  private void recordPersistenceFailure(
      DailyFocusId id, Instant failedAt, OptionalLong attemptedUnpersistedMs, boolean retryable) {
    if (retryable) {
      visitStore.recordRetryableFailure(id, failedAt, attemptedUnpersistedMs);
    } else {
      visitStore.recordNonRetryableFailure(id, attemptedUnpersistedMs);
    }
  }

  private static boolean isRetryable(Throwable failure) {
    boolean retryableException = false;
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      // 연결 예외로 감싸진 인증·제약 오류도 DB가 반환한 SQLSTATE를 기준으로 분류한다.
      if (cause instanceof SQLException sqlException) {
        String sqlState = sqlException.getSQLState();
        if ("57014".equals(sqlState)) {
          // PostgreSQL은 명시적 취소에도 같은 코드를 쓰므로 JDBC 원인에서 타임아웃을 확인한다.
          String message = sqlException.getMessage();
          return sqlException instanceof SQLTimeoutException
              || (message != null && message.lines().findFirst().orElse("")
                  .endsWith("canceling statement due to statement timeout"));
        }
        if (sqlState != null && !sqlState.isBlank()) {
          return RETRYABLE_SQL_STATES.contains(sqlState);
        }
      }
      if (cause instanceof TransientDataAccessException
          || cause instanceof RecoverableDataAccessException
          || cause instanceof SQLTransientException
          || cause instanceof SQLRecoverableException) {
        retryableException = true;
      }
    }
    return retryableException;
  }

  private void clearPendingFocusSave(Set<DailyFocusId> saved, List<DailyFocusId> chunkIds){

    List<DailyFocusId> skippedIds = chunkIds.stream()
        .filter(id -> !saved.contains(id))
        .toList();

    skippedIds.forEach(visitStore::discardFocusForMissingGuest);
  }

}
