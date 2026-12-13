package kkagong.be.global.metrics;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class StudyActivityMetrics implements MeterBinder {

  private final RoomManager roomManager;
  private final GuestStompSessionRegistry sessionRegistry;
  private final InMemoryTimerStore timerStore;

  @Override
  public void bindTo(MeterRegistry registry) {
    Gauge.builder("rooms.active", roomManager, RoomManager::activeRoomCount)
        .description("Rooms currently managed by the server")
        .register(registry);
    Gauge.builder("rooms.seats.occupied", roomManager, RoomManager::occupiedSeatCount)
        .description("Occupied seats, including seats held for reconnection")
        .register(registry);
    Gauge.builder("stomp.sessions.active", sessionRegistry,
            GuestStompSessionRegistry::activeSessionCount)
        .description("Non-revoked STOMP sessions with a signal in the last 60 seconds")
        .register(registry);
    Gauge.builder("timers.running", timerStore, InMemoryTimerStore::runningTimerCount)
        .description("Running focus and break timers")
        .register(registry);
  }
}
