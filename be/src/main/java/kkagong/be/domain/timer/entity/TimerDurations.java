package kkagong.be.domain.timer.entity;

import kkagong.be.domain.timer.entity.TimerState.Phase;

// 한 번의 집중과 이어지는 휴식에 적용하는 세 구간의 길이다.
public record TimerDurations(int focusSeconds, int shortBreakSeconds, int longBreakSeconds) {

  public long durationMs(Phase phase) {
    int seconds = switch (phase) {
      case FOCUS -> focusSeconds;
      case SHORT_BREAK -> shortBreakSeconds;
      case LONG_BREAK -> longBreakSeconds;
    };
    return seconds * 1_000L;
  }
}
