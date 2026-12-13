package kkagong.be.global.metrics;

import io.micrometer.core.instrument.Clock;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.TimeUnit;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.stereotype.Component;

@Component
public class RecentHttpResponseTimes implements ObservationHandler<ServerRequestObservationContext> {

  private static final long WINDOW_NANOS = Duration.ofHours(1).toNanos();
  private static final Object STARTED_AT_NANOS = new Object();

  private final Clock clock;
  private final Deque<CompletedRequest> completedRequests = new ArrayDeque<>();
  private long totalDurationNanos;

  public RecentHttpResponseTimes(MeterRegistry meterRegistry) {
    clock = meterRegistry.config().clock();
  }

  @Override
  public boolean supportsContext(Observation.Context context) {
    return context instanceof ServerRequestObservationContext;
  }

  @Override
  public void onStart(ServerRequestObservationContext context) {
    // 기존 HTTP 관측이 시작됐을 때 요청별 시작 시각을 기록한다.
    context.put(STARTED_AT_NANOS, clock.monotonicTime());
  }

  @Override
  public synchronized void onStop(ServerRequestObservationContext context) {
    // 관측이 두 번 종료돼도 완료된 요청은 한 번만 집계한다.
    if (!(context.remove(STARTED_AT_NANOS) instanceof Long startedAt)) {
      return;
    }

    // 완료 시각 순서대로 저장하고 누적 처리시간을 함께 갱신한다.
    long completedAt = clock.monotonicTime();
    discardExpired(completedAt);
    long durationNanos = completedAt - startedAt;
    completedRequests.addLast(new CompletedRequest(completedAt, durationNanos));
    totalDurationNanos += durationNanos;
  }

  public synchronized Double averageResponseMs() {
    // 요청이 없는 동안에도 조회 시점에 지난 표본을 정리한다.
    discardExpired(clock.monotonicTime());
    if (completedRequests.isEmpty()) {
      return null;
    }
    return (double) totalDurationNanos / completedRequests.size()
        / TimeUnit.MILLISECONDS.toNanos(1);
  }

  private void discardExpired(long now) {
    // 완료된 지 1시간이 지난 요청은 건수와 처리시간 합계에서 함께 뺀다.
    while (!completedRequests.isEmpty()
        && now - completedRequests.getFirst().completedAtNanos() >= WINDOW_NANOS) {
      totalDurationNanos -= completedRequests.removeFirst().durationNanos();
    }
  }

  private record CompletedRequest(long completedAtNanos, long durationNanos) {
  }
}
