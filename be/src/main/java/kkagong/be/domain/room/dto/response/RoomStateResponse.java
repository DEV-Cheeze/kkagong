package kkagong.be.domain.room.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import kkagong.be.domain.guest.dto.GuestProfile;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.global.room.RoomCoffee;
import kkagong.be.global.room.RoomParticipant.TableProp;

public record RoomStateResponse(long roomId, long revision, List<Participant> participants) {

  public record Participant(
      long guestId,
      UUID participationId,
      int seatIndex,
      GuestProfile profile,
      PublicTimer timer,
      Instant visitStartedAt,
      long visitFocusMs,
      String currentTaskTitle,
      TableProp tableProp,
      @JsonInclude(JsonInclude.Include.ALWAYS) RoomCoffee.Snapshot coffee
  ) {
  }

  public record PublicTimer(
      TimerState.Phase phase,
      TimerState.Status status,
      long durationMs,
      Instant serverNow,
      Instant endsAt,
      Long remainingMs
  ) {

    public static PublicTimer from(TimerState state, int focusSeconds, Instant serverNow) {
      // 집중 대기 화면에는 다음 시작에 적용될 현재 설정 시간을 표시한다.
      if (state == null || (state.phase() == TimerState.Phase.FOCUS
          && state.status() == TimerState.Status.READY)) {
        return new PublicTimer(TimerState.Phase.FOCUS, TimerState.Status.READY,
            Duration.ofSeconds(focusSeconds).toMillis(), serverNow, null, null);
      }

      return from(state, serverNow);
    }

    public static PublicTimer from(TimerState state, Instant serverNow) {
      // 실행 중에는 종료 시각으로 남은 시간을 계산하고 일시정지 중에는 고정 잔여시간을 전달한다.
      return new PublicTimer(state.phase(), state.status(), state.durationMs(), serverNow,
          state.endsAt(), state.pausedRemainingMs());
    }
  }
}
