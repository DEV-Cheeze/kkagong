package kkagong.be.domain.timer.service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import kkagong.be.domain.timer.dto.response.TimerNext;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.global.stomp.GuestStompMessageSender;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TimerStatePublisher {

  private final GuestStompMessageSender messageSender;

  public void publishRunning(Long guestId, TimerState state, Instant serverNow, TimerNext next) {
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("intervalId", state.intervalId());
    data.put("phase", state.phase());
    data.put("status", state.status());
    data.put("durationMs", state.durationMs());
    data.put("endsAt", state.endsAt());
    data.put("serverNow", serverNow);
    data.put("next", next);

    sendToGuest(guestId.toString(), Map.of("type", "TIMER_STATE_CHANGED", "data", data));
  }

  public void publishPaused(Long guestId, TimerState state) {
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("intervalId", state.intervalId());
    data.put("status", state.status());
    sendToGuest(guestId.toString(), Map.of("type", "TIMER_STATE_CHANGED", "data", data));
  }

  public void publishReady(Long guestId, TimerState state) {
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("status",  state.status());
    data.put("phase", state.phase());
    data.put("durationMs", state.durationMs());
    sendToGuest(guestId.toString(), Map.of("type", "TIMER_STATE_CHANGED", "data", data));
  }

  public void sendToGuest(String guestName, Map<String, Object> event) {
    messageSender.sendToGuest(guestName, "/queue/timer", event);
  }
}
