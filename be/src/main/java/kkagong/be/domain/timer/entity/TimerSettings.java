package kkagong.be.domain.timer.entity;

public record TimerSettings(
    int focusSeconds,
    int shortBreakSeconds,
    int longBreakSeconds,
    boolean autoTransition
) {

  public TimerDurations durations() {
    return new TimerDurations(focusSeconds, shortBreakSeconds, longBreakSeconds);
  }
}
