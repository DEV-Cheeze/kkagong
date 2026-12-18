package kkagong.be.domain.guest.service;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.TimeGauge;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class FocusPersistenceMetrics implements MeterBinder {

  private final InMemoryVisitStore visitStore;

  @Override
  public void bindTo(MeterRegistry registry) {
    Gauge.builder("focus.persistence.pending.keys", visitStore, InMemoryVisitStore::pendingWriteCount)
        .register(registry);
    TimeGauge.builder("focus.persistence.pending.oldest.age", visitStore, TimeUnit.MILLISECONDS,
            store -> store.oldestPendingSince()
                .map(since -> Math.max(0L, registry.config().clock().wallTime() - since.toEpochMilli()))
                .orElse(0L))
        .register(registry);
  }
}
