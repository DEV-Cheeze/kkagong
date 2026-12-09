package kkagong.be.domain.timer.service;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import kkagong.be.domain.room.service.RoomService;
import kkagong.be.domain.timer.dto.response.TimerNext;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.global.stomp.GuestStompMessageSender;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TimerStatePublisher {

  private final GuestStompMessageSender messageSender;
  private final RoomService roomService;
  private final Clock clock;

  public void publishRunning(Long guestId, TimerState state, Instant serverNow, TimerNext next) {
    // 실제 실행 전환은 저장 이후에 호출되며 개인 탭과 방 구독자에 각각 알린다.
    roomService.publishTimerUpdate(guestId, state, serverNow);
    publishPersonalRunning(guestId, state, serverNow, next);
  }

  public void publishPersonalRunning(Long guestId, TimerState state, Instant serverNow, TimerNext next) {
    // 개인 실행 상태와 다음 구간 예고의 응답 형식은 기존과 동일하게 보낸다.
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
    // 방에는 저장된 일시정지 상태와 멈춘 시점의 잔여시간을 보낸다.
    roomService.publishTimerUpdate(guestId, state, clock.instant());
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("intervalId", state.intervalId());
    data.put("status", state.status());
    sendToGuest(guestId.toString(), Map.of("type", "TIMER_STATE_CHANGED", "data", data));
  }

  public void publishReady(Long guestId, TimerState state) {
    // 정지 또는 자연 종료 후 확정된 대기 상태를 방에도 반영한다.
    roomService.publishTimerUpdate(guestId, state, clock.instant());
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
