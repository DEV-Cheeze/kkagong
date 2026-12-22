package kkagong.be.domain.guest.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import kkagong.be.domain.guest.entity.GuestSetting;

public record TimerSettingsResponse(
    int focusSeconds,
    int shortBreakSeconds,
    int longBreakSeconds,
    boolean autoTransition
) {

  // 구버전 프론트가 전환 중에도 설정을 읽을 수 있도록 분 표시값을 함께 제공한다.
  @JsonProperty("focusMinutes")
  public int focusMinutes() {
    return focusSeconds / 60;
  }

  @JsonProperty("shortBreakMinutes")
  public int shortBreakMinutes() {
    return shortBreakSeconds / 60;
  }

  @JsonProperty("longBreakMinutes")
  public int longBreakMinutes() {
    return longBreakSeconds / 60;
  }


  // 일부 항목만 변경해도 저장된 타이머 설정 전체를 반환한다.
  public static TimerSettingsResponse from(GuestSetting setting) {
    return new TimerSettingsResponse(setting.getFocusSeconds(), setting.getShortBreakSeconds(),
        setting.getLongBreakSeconds(), setting.isAutoTransition());
  }
}
