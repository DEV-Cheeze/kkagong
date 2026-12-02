package kkagong.be.domain.guest.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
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
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import kkagong.be.domain.guest.dto.DailyFocusSaveSnapshot;
import kkagong.be.domain.guest.dto.FocusQueryJson;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.repository.DailyFocusRepository;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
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
  private static final Instant START_AT = Instant.parse("2026-12-02T00:00:00Z");
  private static final long UNPERSISTED_MS = 180_000L;
  private static final long ADDITIONAL_MS = 10_000L;
  private static final String EXHAUSTED_METRIC = "focus.persistence.retry.exhausted";

  private final Clock clock = mock(Clock.class);
  private final ChunkWriter chunkWriter = mock(ChunkWriter.class);
  private final DailyFocusRepository dailyFocusRepository = mock(DailyFocusRepository.class);
  private final InMemoryTimerStore timerStore = new InMemoryTimerStore();
  private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
  private final InMemoryVisitStore visitStore =
      new InMemoryVisitStore(dailyFocusRepository, timerStore, meterRegistry);
  private final FocusSettlementScheduler scheduler = new FocusSettlementScheduler(
      timerStore, visitStore, mock(FocusSettlementService.class), clock, chunkWriter);

  @BeforeEach
  void setUp() {
    when(clock.instant()).thenReturn(START_AT);
    when(dailyFocusRepository.findById(FOCUS_ID)).thenReturn(Optional.empty());
    settleFocus(UNPERSISTED_MS);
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

    when(clock.instant()).thenReturn(START_AT.plus(Duration.ofHours(1)));
    scheduler.retryPendingFocus();
    scheduler.persistPendingFocus();
    verify(chunkWriter).saveChunk(anyList());
  }

  @Test
  @DisplayName("10번째 재시도까지 실패하면 두 대기 목록에서 키를 지운다")
  void tenthFailureClearsBothPendingLists() {
    Instant tenthRetryAt = failThroughNinthRetry();

    when(clock.instant()).thenReturn(tenthRetryAt);
    scheduler.retryPendingFocus();

    verify(chunkWriter, times(11)).saveChunk(anyList());
    assertThat(visitStore.findAllRetryIds()).isEmpty();
    assertThat(visitStore.pendingWritesGuestIds()).isEmpty();
    assertThat(meterRegistry.get(EXHAUSTED_METRIC).counter().count()).isEqualTo(1.0);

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

    doAnswer(invocation -> Optional.of(invocation.getArgument(0)))
        .when(chunkWriter).saveChunk(anyList());
    when(clock.instant()).thenReturn(tenthRetryAt.plus(Duration.ofHours(1)));
    scheduler.retryPendingFocus();
    verify(chunkWriter, times(11)).saveChunk(anyList());
    scheduler.persistPendingFocus();

    verify(chunkWriter).saveChunk(List.of(snapshot(UNPERSISTED_MS + ADDITIONAL_MS)));
    assertThat(visitStore.pendingWritesGuestIds()).isEmpty();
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
    timerStore.readLocked(GUEST_ID, ignored -> {
      for (int day = 1; day <= 100; day++) {
        visitStore.addSettledFocus(GUEST_ID, Map.of(FOCUS_DATE.minusDays(day), UNPERSISTED_MS));
      }
      return null;
    });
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
    timerStore.readLocked(GUEST_ID, ignored -> {
      visitStore.addSettledFocus(GUEST_ID, Map.of(FOCUS_DATE, focusMs));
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
