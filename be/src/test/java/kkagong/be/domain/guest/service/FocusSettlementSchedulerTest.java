package kkagong.be.domain.guest.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.MockClock;
import io.micrometer.core.instrument.simple.SimpleConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.lang.management.ManagementFactory;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import kkagong.be.domain.admin.service.DailyFocusStatisticsService;
import kkagong.be.domain.guest.dto.DailyFocusSaveSnapshot;
import kkagong.be.domain.guest.dto.FocusQueryJson;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.repository.DailyFocusRepository;
import kkagong.be.domain.guest.repository.GuestSettingRepository;
import kkagong.be.domain.sanction.service.GuestRestrictionService;
import kkagong.be.domain.timer.entity.TimerSettings;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.entity.TimerState.Phase;
import kkagong.be.domain.timer.entity.TimerState.Status;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.domain.timer.service.TaskService;
import kkagong.be.domain.timer.service.TimerService;
import kkagong.be.domain.timer.service.TimerStatePublisher;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import kkagong.be.global.task.TimerTaskManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.QueryTimeoutException;

class FocusSettlementSchedulerTest {

  private static final Long GUEST_ID = 42L;
  private static final LocalDate FOCUS_DATE = LocalDate.of(2026, 12, 2);
  private static final DailyFocusId FOCUS_ID = new DailyFocusId(GUEST_ID, FOCUS_DATE);
  private static final Instant SEOUL_MIDNIGHT = Instant.parse("2026-12-01T15:00:00Z");
  private static final Instant START_AT = Instant.parse("2026-12-02T00:00:00Z");
  private static final long UNPERSISTED_MS = 180_000L;
  private static final long ADDITIONAL_MS = 10_000L;
  private static final String EXHAUSTED_METRIC = "focus.persistence.retry.exhausted";
  private static final String EVICTED_METRIC = "focus.persistence.buffer.evicted";

  private final Clock clock = mock(Clock.class);
  private final ChunkWriter chunkWriter = mock(ChunkWriter.class);
  private final DailyFocusRepository dailyFocusRepository = mock(DailyFocusRepository.class);
  private final InMemoryTimerStore timerStore = new InMemoryTimerStore(clock);
  private final MockClock metricsClock = new MockClock();
  private final SimpleMeterRegistry meterRegistry =
      new SimpleMeterRegistry(SimpleConfig.DEFAULT, metricsClock);
  private final InMemoryVisitStore visitStore =
      new InMemoryVisitStore(dailyFocusRepository, timerStore, meterRegistry, clock);
  private final FocusSettlementService settlementService =
      new FocusSettlementService(timerStore, visitStore);
  private final GuestStompSessionRegistry sessionRegistry = mock(GuestStompSessionRegistry.class);
  private final FocusSettlementScheduler scheduler = new FocusSettlementScheduler(
      timerStore, visitStore, settlementService, clock, chunkWriter, meterRegistry, sessionRegistry,
      mock(DailyFocusStatisticsService.class));

  @BeforeEach
  void setUp() {
    when(clock.instant()).thenReturn(START_AT);
    when(dailyFocusRepository.findTotalMsForGuest(eq(GUEST_ID), any(LocalDate.class)))
        .thenReturn(Optional.of(0L));
    new FocusPersistenceMetrics(visitStore).bindTo(meterRegistry);
    settleFocus(UNPERSISTED_MS);
  }

  @Test
  @DisplayName("대기 건수와 가장 오래된 대기 시간이 대기 목록을 따라 갱신된다")
  void pendingMetricsFollowOldestQueuedKey() {
    var pendingCount = meterRegistry.get("focus.persistence.pending.keys").gauge();
    var oldestAge = meterRegistry.get("focus.persistence.pending.oldest.age").timeGauge();

    assertThat(pendingCount.value()).isEqualTo(1.0);
    assertThat(oldestAge.value(TimeUnit.SECONDS)).isZero();

    metricsClock.add(Duration.ofSeconds(30));
    addPendingFocusDays(1);
    settleFocus(ADDITIONAL_MS);

    assertThat(pendingCount.value()).isEqualTo(2.0);
    assertThat(oldestAge.value(TimeUnit.SECONDS)).isEqualTo(30.0);

    metricsClock.add(Duration.ofSeconds(5));
    visitStore.removePendingWritesById(FOCUS_ID);

    assertThat(pendingCount.value()).isEqualTo(1.0);
    assertThat(oldestAge.value(TimeUnit.SECONDS)).isEqualTo(5.0);

    visitStore.removePendingWritesById(new DailyFocusId(GUEST_ID, FOCUS_DATE.minusDays(1)));

    assertThat(pendingCount.value()).isZero();
    assertThat(oldestAge.value(TimeUnit.SECONDS)).isZero();
  }

  @Test
  @DisplayName("정기 저장과 재시도 소요 시간을 각각 기록한다")
  void recordsRegularAndRetryBatchDurationsSeparately() {
    when(chunkWriter.saveChunk(anyList()))
        .thenAnswer(invocation -> {
          metricsClock.add(Duration.ofMillis(40));
          throw statementTimeout();
        })
        .thenAnswer(invocation -> {
          metricsClock.add(Duration.ofMillis(25));
          return Optional.of(invocation.getArgument(0));
        });

    scheduler.persistPendingFocus();
    when(clock.instant()).thenReturn(START_AT.plusSeconds(60));
    scheduler.retryPendingFocus();

    var regular = meterRegistry.get("focus.persistence.batch.duration").tag("kind", "regular").timer();
    var retry = meterRegistry.get("focus.persistence.batch.duration").tag("kind", "retry").timer();
    assertThat(regular.count()).isEqualTo(1L);
    assertThat(regular.totalTime(TimeUnit.MILLISECONDS)).isEqualTo(40.0);
    assertThat(retry.count()).isEqualTo(1L);
    assertThat(retry.totalTime(TimeUnit.MILLISECONDS)).isEqualTo(25.0);
  }

  @ParameterizedTest
  @MethodSource("confirmedTimeouts")
  @DisplayName("57014 시간 초과는 기한에 재시도하고 성공하면 두 대기 목록에서 키를 제거한다")
  void confirmedTimeoutIsRetriedAndClearedOnSuccess(SQLException cause) {
    when(chunkWriter.saveChunk(anyList()))
        .thenThrow(new QueryTimeoutException("집중시간 저장 시간 초과", cause))
        .thenAnswer(invocation -> Optional.of(invocation.getArgument(0)));

    scheduler.persistPendingFocus();

    assertThat(visitStore.findAllRetryIds()).containsExactly(FOCUS_ID);
    assertThat(visitStore.pendingWritesGuestIds()).containsExactly(FOCUS_ID);
    assertThat(visitStore.hasDiscardedFocus(FOCUS_ID)).isFalse();

    when(clock.instant()).thenReturn(START_AT.plusSeconds(59));
    scheduler.retryPendingFocus();
    scheduler.persistPendingFocus();
    verify(chunkWriter).saveChunk(anyList());

    when(clock.instant()).thenReturn(START_AT.plusSeconds(60));
    scheduler.retryPendingFocus();

    verify(chunkWriter, times(2)).saveChunk(List.of(snapshot(UNPERSISTED_MS)));
    assertThat(visitStore.findAllRetryIds()).isEmpty();
    assertThat(visitStore.pendingWritesGuestIds()).isEmpty();
  }

  @Test
  @DisplayName("57014 일반 취소는 Spring이 시간 초과로 감싸도 재시도에서 제외한다")
  void explicitCancellationIsNotRetried() {
    SQLException cause = new SQLException("ERROR: canceling statement due to user request", "57014");
    when(chunkWriter.saveChunk(anyList()))
        .thenThrow(new QueryTimeoutException("집중시간 저장 취소", cause));

    scheduler.persistPendingFocus();

    assertThat(visitStore.findAllRetryIds()).isEmpty();
    assertThat(visitStore.pendingWritesGuestIds()).isEmpty();
    assertThat(meterRegistry.get("focus.persistence.failure.non_retryable").counter().count())
        .isEqualTo(1.0);
    assertThat(visitStore.hasDiscardedFocus(FOCUS_ID)).isTrue();

    when(clock.instant()).thenReturn(START_AT.plus(Duration.ofHours(1)));
    scheduler.retryPendingFocus();
    scheduler.persistPendingFocus();
    verify(chunkWriter).saveChunk(anyList());
  }

  @Test
  @DisplayName("10번째 재시도까지 실패하면 두 대기 목록에서 키를 지운다")
  void tenthFailureClearsBothPendingLists() {
    Instant tenthRetryAt = failThroughNinthRetry();
    assertThat(visitStore.hasDiscardedFocus(FOCUS_ID)).isFalse();

    when(clock.instant()).thenReturn(tenthRetryAt);
    scheduler.retryPendingFocus();

    verify(chunkWriter, times(11)).saveChunk(anyList());
    assertThat(visitStore.findAllRetryIds()).isEmpty();
    assertThat(visitStore.pendingWritesGuestIds()).isEmpty();
    assertThat(meterRegistry.get(EXHAUSTED_METRIC).counter().count()).isEqualTo(1.0);
    assertThat(visitStore.hasDiscardedFocus(FOCUS_ID)).isTrue();

    when(clock.instant()).thenReturn(tenthRetryAt.plus(Duration.ofHours(1)));
    scheduler.retryPendingFocus();
    scheduler.persistPendingFocus();
    verify(chunkWriter, times(11)).saveChunk(anyList());
  }

  @Test
  @DisplayName("마지막 시도 중 새로 정산된 시간은 다음 정기 배치에서 함께 저장한다")
  void tenthFailureRetainsNewSettlementForNextBatch() {
    Instant tenthRetryAt = failThroughNinthRetry();
    doAnswer(invocation -> {
      settleFocus(ADDITIONAL_MS);
      throw statementTimeout();
    }).when(chunkWriter).saveChunk(anyList());

    when(clock.instant()).thenReturn(tenthRetryAt);
    scheduler.retryPendingFocus();

    verify(chunkWriter, times(11)).saveChunk(List.of(snapshot(UNPERSISTED_MS)));
    assertThat(visitStore.findAllRetryIds()).isEmpty();
    assertThat(visitStore.pendingWritesGuestIds()).containsExactly(FOCUS_ID);
    assertThat(meterRegistry.get(EXHAUSTED_METRIC).counter().count()).isEqualTo(1.0);
    assertThat(visitStore.hasDiscardedFocus(FOCUS_ID)).isFalse();

    doAnswer(invocation -> Optional.of(invocation.getArgument(0)))
        .when(chunkWriter).saveChunk(anyList());
    when(clock.instant()).thenReturn(tenthRetryAt.plus(Duration.ofHours(1)));
    scheduler.retryPendingFocus();
    verify(chunkWriter, times(11)).saveChunk(anyList());
    scheduler.persistPendingFocus();

    verify(chunkWriter).saveChunk(List.of(snapshot(UNPERSISTED_MS + ADDITIONAL_MS)));
    assertThat(visitStore.pendingWritesGuestIds()).isEmpty();
  }

  @Test
  @DisplayName("정기 저장 후 대기 키가 정확히 1,000건이면 폐기하지 않는다")
  void doesNotEvictWhenRegularSaveBringsBufferToLimit() {
    addPendingFocusDays(1_000);
    Set<DailyFocusId> retryIds = new HashSet<>(visitStore.pendingWritesGuestIds());
    retryIds.remove(FOCUS_ID);
    retryIds.forEach(id -> visitStore.recordRetryableFailure(id, START_AT, OptionalLong.empty()));
    when(chunkWriter.saveChunk(anyList()))
        .thenAnswer(invocation -> Optional.of(invocation.getArgument(0)));

    scheduler.persistPendingFocus();

    verify(chunkWriter).saveChunk(List.of(snapshot(UNPERSISTED_MS)));
    assertThat(visitStore.pendingWritesGuestIds())
        .hasSize(1_000)
        .containsExactlyInAnyOrderElementsOf(retryIds);
    assertThat(visitStore.findAllRetryIds()).containsExactlyInAnyOrderElementsOf(retryIds);
    assertThat(meterRegistry.find(EVICTED_METRIC).counter()).isNull();
    assertThat(visitStore.hasDiscardedFocus(FOCUS_ID)).isFalse();
  }

  @Test
  @DisplayName("정기 저장 실패 후 초과분만 등록 순서로 폐기하고 이후 새 정산분은 보존한다")
  void evictsOnlyOldestExcessAndRetainsNewSettlements() {
    long persistedMs = 120_000L;
    when(dailyFocusRepository.findTotalMsForGuest(GUEST_ID, FOCUS_DATE))
        .thenReturn(Optional.of(persistedMs));
    addPendingFocusDays(1_002);
    settleFocus(ADDITIONAL_MS);
    Set<DailyFocusId> expectedEvictions = Set.of(FOCUS_ID,
        new DailyFocusId(GUEST_ID, FOCUS_DATE.minusDays(1)),
        new DailyFocusId(GUEST_ID, FOCUS_DATE.minusDays(2)));
    Set<DailyFocusId> retainedIds = new HashSet<>(visitStore.pendingWritesGuestIds());
    retainedIds.removeAll(expectedEvictions);
    visitStore.recordRetryableFailure(FOCUS_ID, START_AT, OptionalLong.empty());
    doThrow(statementTimeout()).when(chunkWriter).saveChunk(anyList());

    scheduler.persistPendingFocus();

    assertThat(visitStore.pendingWritesGuestIds())
        .hasSize(1_000)
        .containsExactlyInAnyOrderElementsOf(retainedIds);
    assertThat(visitStore.findDueRetryIds(START_AT.plusSeconds(60)))
        .containsExactlyInAnyOrderElementsOf(retainedIds);
    assertThat(meterRegistry.get(EVICTED_METRIC).counter().count()).isEqualTo(3.0);
    assertThat(visitStore.hasDiscardedFocus(FOCUS_ID)).isTrue();
    assertThat(visitStore.hasDiscardedFocus(new DailyFocusId(GUEST_ID, FOCUS_DATE.minusDays(1))))
        .isFalse();

    settleFocus(ADDITIONAL_MS);

    assertThat(visitStore.pendingWritesGuestIds()).contains(FOCUS_ID);
    assertThat(visitStore.findAllRetryIds()).doesNotContain(FOCUS_ID);
    assertThat(visitStore.hasDiscardedFocus(FOCUS_ID)).isTrue();
    assertThat(visitStore.selectPersistItems(FOCUS_ID)).hasValueSatisfying(snapshot -> {
      assertThat(snapshot.oldUnpersistedMs()).isEqualTo(ADDITIONAL_MS);
      assertThat(snapshot.queryRow().totalMs()).isEqualTo(persistedMs + ADDITIONAL_MS);
    });
  }

  @Test
  @DisplayName("정기 배치 후 서울 기준 이전 날짜의 저장 완료 캐시만 정리한다")
  void regularBatchClearsOnlyPersistedPriorDays() {
    addPendingFocusDays(3);
    LocalDate savedDate = FOCUS_DATE.minusDays(1);
    LocalDate pendingDate = FOCUS_DATE.minusDays(2);
    LocalDate retryDate = FOCUS_DATE.minusDays(3);
    DailyFocusId savedId = new DailyFocusId(GUEST_ID, savedDate);
    DailyFocusId pendingId = new DailyFocusId(GUEST_ID, pendingDate);
    DailyFocusId retryId = new DailyFocusId(GUEST_ID, retryDate);
    when(dailyFocusRepository.findTotalMsForGuest(GUEST_ID, savedDate))
        .thenReturn(Optional.of(0L), Optional.of(UNPERSISTED_MS));

    assertThat(visitStore.findDailyFocusByKey(retryId)).isEqualTo(UNPERSISTED_MS);
    visitStore.recordRetryableFailure(retryId, SEOUL_MIDNIGHT.minusSeconds(1),
        OptionalLong.of(UNPERSISTED_MS));
    when(chunkWriter.saveChunk(anyList())).thenAnswer(invocation -> {
      // 스냅샷 수집 이후 정산된 시간은 이 청크의 저장 범위에 포함되지 않는다.
      settleFocus(pendingDate, ADDITIONAL_MS);
      return Optional.of(invocation.getArgument(0));
    });

    when(clock.instant()).thenReturn(SEOUL_MIDNIGHT);
    scheduler.persistPendingFocus();

    assertThat(visitStore.pendingWritesGuestIds()).containsExactlyInAnyOrder(pendingId, retryId);
    assertThat(visitStore.findAllRetryIds()).containsExactly(retryId);
    assertThat(visitStore.findDailyFocusByKey(savedId)).isEqualTo(UNPERSISTED_MS);
    verify(dailyFocusRepository, times(2)).findTotalMsForGuest(GUEST_ID, savedDate);
    assertThat(visitStore.findDailyFocusByKey(FOCUS_ID)).isEqualTo(UNPERSISTED_MS);
    verify(dailyFocusRepository).findTotalMsForGuest(GUEST_ID, FOCUS_DATE);
    assertThat(visitStore.selectPersistItems(pendingId)).hasValueSatisfying(snapshot -> {
      assertThat(snapshot.oldUnpersistedMs()).isEqualTo(ADDITIONAL_MS);
      assertThat(snapshot.queryRow().totalMs()).isEqualTo(UNPERSISTED_MS + ADDITIONAL_MS);
    });
    verify(dailyFocusRepository).findTotalMsForGuest(GUEST_ID, pendingDate);
    assertThat(visitStore.findDailyFocusByKey(retryId)).isEqualTo(UNPERSISTED_MS);
    verify(dailyFocusRepository).findTotalMsForGuest(GUEST_ID, retryDate);
  }

  @Test
  @DisplayName("지난 날짜 캐시 정리가 게스트 락을 기다리는 동안 새 정산분을 보존한다")
  void retainsFocusSettledWhileWaitingForCacheCleanupLock() throws Exception {
    when(chunkWriter.saveChunk(anyList()))
        .thenAnswer(invocation -> Optional.of(invocation.getArgument(0)));
    scheduler.persistPendingFocus();
    assertThat(visitStore.pendingWritesGuestIds()).isEmpty();

    when(clock.instant()).thenReturn(SEOUL_MIDNIGHT.plus(Duration.ofDays(1)));
    AtomicReference<Thread> cleanupThread = new AtomicReference<>();
    long guestLockOwnerId = Thread.currentThread().threadId();
    var threadMonitor = ManagementFactory.getThreadMXBean();
    try (var executor = Executors.newSingleThreadExecutor()) {
      var cleanupResult = timerStore.readLocked(GUEST_ID, ignored -> {
        var batch = executor.submit(() -> {
          cleanupThread.set(Thread.currentThread());
          scheduler.persistPendingFocus();
        });
        await("지난 날짜 캐시 정리의 게스트 락 대기").atMost(Duration.ofSeconds(5)).until(() -> {
          Thread thread = cleanupThread.get();
          var info = thread == null ? null : threadMonitor.getThreadInfo(thread.threadId());
          // ReentrantLock은 대기 스레드를 park하므로 락 소유자와 WAITING 상태를 함께 확인한다.
          return info != null && info.getThreadState() == Thread.State.WAITING
              && info.getLockOwnerId() == guestLockOwnerId;
        });

        // 정리 후보가 선택된 다음, 먼저 락을 잡은 정산 경로에서 시간을 추가한다.
        visitStore.addSettledFocus(GUEST_ID, Map.of(FOCUS_DATE, ADDITIONAL_MS));
        return batch;
      });
      cleanupResult.get(5, TimeUnit.SECONDS);
    }

    verify(chunkWriter).saveChunk(List.of(snapshot(UNPERSISTED_MS)));
    assertThat(visitStore.pendingWritesGuestIds()).containsExactly(FOCUS_ID);
    assertThat(visitStore.selectPersistItems(FOCUS_ID)).hasValueSatisfying(snapshot -> {
      assertThat(snapshot.oldUnpersistedMs()).isEqualTo(ADDITIONAL_MS);
      assertThat(snapshot.queryRow().totalMs()).isEqualTo(UNPERSISTED_MS + ADDITIONAL_MS);
    });
    verify(dailyFocusRepository).findTotalMsForGuest(GUEST_ID, FOCUS_DATE);
  }

  @Test
  void discardingPreviousDayFocusDoesNotRecordNotice() {
    when(clock.instant()).thenReturn(START_AT.plus(Duration.ofDays(1)));

    visitStore.recordNonRetryableFailure(FOCUS_ID, OptionalLong.of(UNPERSISTED_MS));

    assertThat(visitStore.pendingWritesGuestIds()).isEmpty();
    assertThat(visitStore.hasDiscardedFocus(FOCUS_ID)).isFalse();
    assertThat(visitStore.hasDiscardedFocus(new DailyFocusId(GUEST_ID, FOCUS_DATE.plusDays(1))))
        .isFalse();
  }

  @Test
  void regularBatchClearsPreviousDayFocusLossNotice() {
    visitStore.recordNonRetryableFailure(FOCUS_ID, OptionalLong.of(UNPERSISTED_MS));
    assertThat(visitStore.hasDiscardedFocus(FOCUS_ID)).isTrue();

    when(clock.instant()).thenReturn(START_AT.plus(Duration.ofDays(1)));
    scheduler.persistPendingFocus();

    assertThat(visitStore.hasDiscardedFocus(FOCUS_ID)).isFalse();
  }

  @Test
  void latePersistenceFailureDoesNotRestoreDeletedGuestNotice() {
    visitStore.recordNonRetryableFailure(FOCUS_ID, OptionalLong.of(UNPERSISTED_MS));
    assertThat(visitStore.hasDiscardedFocus(FOCUS_ID)).isTrue();

    timerStore.clearGuest(GUEST_ID, () -> visitStore.clearGuestData(GUEST_ID));
    visitStore.recordNonRetryableFailure(FOCUS_ID, OptionalLong.empty());

    assertThat(visitStore.hasDiscardedFocus(FOCUS_ID)).isFalse();
  }

  @Test
  @DisplayName("저장 대기 버퍼가 찬 상태에서 DB 쓰기가 막혀도 타이머를 조작하고 자동 전환한다")
  void timerOperationsContinueDuringFailedSaveWithFullBuffer() throws Exception {
    addPendingFocusDays(1_000);
    GuestSettingRepository settings = mock(GuestSettingRepository.class);
    when(settings.findTimerSettings(GUEST_ID))
        .thenReturn(Optional.of(new TimerSettings(1500, 300, 900, true)));
    TimerTaskManager taskManager = mock(TimerTaskManager.class);
    TimerStatePublisher publisher = mock(TimerStatePublisher.class);
    TaskService taskService =
        new TaskService(timerStore, clock, publisher, settings, taskManager, settlementService,
            sessionRegistry);
    TimerService timerService =
        new TimerService(timerStore, taskManager, clock, taskService, publisher, settlementService,
            mock(GuestRestrictionService.class));

    CountDownLatch saveWaiting = new CountDownLatch(1);
    CountDownLatch failSave = new CountDownLatch(1);
    doAnswer(invocation -> {
      saveWaiting.countDown();
      assertThat(failSave.await(10, TimeUnit.SECONDS)).isTrue();
      throw statementTimeout();
    }).when(chunkWriter).saveChunk(anyList());

    try (var executor = Executors.newFixedThreadPool(2)) {
      try {
        var batch = executor.submit(scheduler::persistPendingFocus);
        assertThat(saveWaiting.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(visitStore.pendingWritesGuestIds()).hasSize(1_001);

        var timerActions = executor.submit(() -> {
          timerService.start(GUEST_ID, null);
          TimerState started = timerStore.find(GUEST_ID).orElseThrow();
          assertThat(started.status()).isEqualTo(Status.RUNNING);
          assertThat(started.phase()).isEqualTo(Phase.FOCUS);

          when(clock.instant()).thenReturn(START_AT.plusSeconds(10));
          timerService.pause(GUEST_ID, started.intervalId());
          assertThat(timerStore.find(GUEST_ID)).hasValueSatisfying(paused ->
              assertThat(paused.status()).isEqualTo(Status.PAUSED));

          when(clock.instant()).thenReturn(START_AT.plusSeconds(20));
          timerService.resume(GUEST_ID, started.intervalId());
          TimerState resumed = timerStore.find(GUEST_ID).orElseThrow();
          assertThat(resumed.status()).isEqualTo(Status.RUNNING);
          assertThat(resumed.intervalId()).isEqualTo(started.intervalId());

          when(clock.instant()).thenReturn(resumed.endsAt());
          taskService.finishIfDue(GUEST_ID, resumed.intervalId(), resumed.endsAt());
        });

        timerActions.get(5, TimeUnit.SECONDS);
        assertThat(batch.isDone()).isFalse();
        assertThat(timerStore.find(GUEST_ID)).hasValueSatisfying(next -> {
          assertThat(next.status()).isEqualTo(Status.RUNNING);
          assertThat(next.phase()).isEqualTo(Phase.SHORT_BREAK);
        });

        failSave.countDown();
        batch.get(5, TimeUnit.SECONDS);
      } finally {
        failSave.countDown();
      }
    }

    assertThat(visitStore.pendingWritesGuestIds()).hasSize(1_000);
    assertThat(meterRegistry.get(EVICTED_METRIC).counter().count()).isEqualTo(1.0);
  }

  @ParameterizedTest(name = "{0}")
  @EnumSource(ScheduledSave.class)
  @DisplayName("진행 중인 배치가 메모리 반영까지 마친 뒤 종료 저장을 시작한다")
  void shutdownWaitsForScheduledSave(ScheduledSave scheduledSave) throws Exception {
    Runnable batch = scheduler::persistPendingFocus;
    if (scheduledSave == ScheduledSave.RETRY) {
      doThrow(statementTimeout()).when(chunkWriter).saveChunk(anyList());
      scheduler.persistPendingFocus();
      when(clock.instant()).thenReturn(START_AT.plusSeconds(60));
      batch = scheduler::retryPendingFocus;
    }

    CountDownLatch batchReachedDatabase = new CountDownLatch(1);
    CountDownLatch allowBatchCommit = new CountDownLatch(1);
    doAnswer(invocation -> Optional.of(invocation.getArgument(0)))
        .when(chunkWriter).saveChunk(anyList());
    doAnswer(invocation -> {
      batchReachedDatabase.countDown();
      assertThat(allowBatchCommit.await(5, TimeUnit.SECONDS)).isTrue();
      return Optional.of(invocation.getArgument(0));
    }).when(chunkWriter).saveChunk(List.of(snapshot(UNPERSISTED_MS)));

    FocusShutdownLifecycle lifecycle = new FocusShutdownLifecycle(scheduler);
    lifecycle.start();
    AtomicReference<Thread> shutdownThread = new AtomicReference<>();

    try (var executor = Executors.newFixedThreadPool(2)) {
      try {
        var batchResult = executor.submit(batch);
        assertThat(batchReachedDatabase.await(5, TimeUnit.SECONDS)).isTrue();
        settleFocus(ADDITIONAL_MS);

        var shutdownResult = executor.submit(() -> {
          shutdownThread.set(Thread.currentThread());
          lifecycle.stop();
        });
        await().atMost(Duration.ofSeconds(2)).until(() -> {
          Thread thread = shutdownThread.get();
          return thread != null && thread.getState() == Thread.State.TIMED_WAITING;
        });
        assertThat(shutdownResult.isDone()).isFalse();
        verify(chunkWriter, times(scheduledSave == ScheduledSave.RETRY ? 2 : 1))
            .saveChunk(anyList());

        allowBatchCommit.countDown();
        batchResult.get(5, TimeUnit.SECONDS);
        shutdownResult.get(5, TimeUnit.SECONDS);
      } finally {
        allowBatchCommit.countDown();
      }
    }

    // 앞선 커밋을 반영했으므로 마지막 저장의 미저장분은 새로 정산한 10초다.
    verify(chunkWriter).saveChunk(List.of(new DailyFocusSaveSnapshot(
        FOCUS_ID, new FocusQueryJson(GUEST_ID, FOCUS_DATE, UNPERSISTED_MS + ADDITIONAL_MS),
        ADDITIONAL_MS)));
    assertThat(visitStore.pendingWritesGuestIds()).isEmpty();
    assertThat(visitStore.findAllRetryIds()).isEmpty();
  }

  @Test
  @DisplayName("종료 마감이 지나면 커밋된 청크만 메모리에 반영하고 다음 청크는 저장하지 않는다")
  void shutdownDeadlineKeepsCommittedChunkAndSkipsNextChunk() throws InterruptedException {
    // 기존 키 하나에 100개를 추가해 100건과 1건짜리 청크를 만든다.
    addPendingFocusDays(100);
    Set<DailyFocusId> originalIds = visitStore.pendingWritesGuestIds();
    Set<DailyFocusId> committedIds = new HashSet<>();
    AtomicLong nanoTime = new AtomicLong();

    when(chunkWriter.saveChunk(anyList())).thenAnswer(invocation -> {
      List<DailyFocusSaveSnapshot> chunk = invocation.getArgument(0);
      chunk.forEach(snapshot -> committedIds.add(snapshot.id()));
      nanoTime.set(TimeUnit.SECONDS.toNanos(10));
      return Optional.of(chunk);
    });

    scheduler.flushOnShutdown(nanoTime::get);

    verify(chunkWriter).saveChunk(anyList());
    assertThat(committedIds).hasSize(100);
    Set<DailyFocusId> skippedIds = new HashSet<>(originalIds);
    skippedIds.removeAll(committedIds);
    assertThat(skippedIds).hasSize(1);
    assertThat(visitStore.pendingWritesGuestIds()).containsExactlyInAnyOrderElementsOf(skippedIds);

    // 이미 커밋된 키를 다시 정산하면 새로 추가된 시간만 미저장분으로 잡힌다.
    DailyFocusId committedId = committedIds.iterator().next();
    timerStore.readLocked(GUEST_ID, ignored -> {
      visitStore.addSettledFocus(GUEST_ID, Map.of(committedId.getFocusDate(), ADDITIONAL_MS));
      assertThat(visitStore.selectPersistItems(committedId)).hasValueSatisfying(snapshot -> {
        assertThat(snapshot.oldUnpersistedMs()).isEqualTo(ADDITIONAL_MS);
        assertThat(snapshot.queryRow().totalMs()).isEqualTo(UNPERSISTED_MS + ADDITIONAL_MS);
      });
      return null;
    });
  }

  private enum ScheduledSave {
    REGULAR, RETRY
  }

  private Instant failThroughNinthRetry() {
    doThrow(statementTimeout()).when(chunkWriter).saveChunk(anyList());
    scheduler.persistPendingFocus();

    Instant retryAt = START_AT;
    for (int delayMinutes : List.of(1, 2, 4, 8, 10, 10, 10, 10, 10)) {
      retryAt = retryAt.plus(Duration.ofMinutes(delayMinutes));
      when(clock.instant()).thenReturn(retryAt);
      scheduler.retryPendingFocus();
    }

    verify(chunkWriter, times(10)).saveChunk(anyList());
    assertThat(visitStore.findAllRetryIds()).containsExactly(FOCUS_ID);
    assertThat(meterRegistry.find(EXHAUSTED_METRIC).counter()).isNull();
    return retryAt.plus(Duration.ofMinutes(10));
  }

  private void settleFocus(long focusMs) {
    settleFocus(FOCUS_DATE, focusMs);
  }

  private void settleFocus(LocalDate focusDate, long focusMs) {
    timerStore.readLocked(GUEST_ID, ignored -> {
      visitStore.addSettledFocus(GUEST_ID, Map.of(focusDate, focusMs));
      return null;
    });
  }

  private void addPendingFocusDays(int days) {
    timerStore.readLocked(GUEST_ID, ignored -> {
      for (int day = 1; day <= days; day++) {
        visitStore.addSettledFocus(GUEST_ID, Map.of(FOCUS_DATE.minusDays(day), UNPERSISTED_MS));
      }
      return null;
    });
  }

  private static DailyFocusSaveSnapshot snapshot(long totalMs) {
    return new DailyFocusSaveSnapshot(
        FOCUS_ID, new FocusQueryJson(GUEST_ID, FOCUS_DATE, totalMs), totalMs);
  }

  private static QueryTimeoutException statementTimeout() {
    return new QueryTimeoutException("집중시간 저장 시간 초과",
        new SQLException("ERROR: canceling statement due to statement timeout", "57014"));
  }

  private static Stream<SQLException> confirmedTimeouts() {
    return Stream.of(
        new SQLException("ERROR: canceling statement due to statement timeout", "57014"),
        new SQLTimeoutException("JDBC 쿼리 시간 초과", "57014"));
  }
}
