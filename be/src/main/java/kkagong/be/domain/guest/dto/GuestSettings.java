package kkagong.be.domain.guest.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import kkagong.be.domain.guest.entity.GuestSetting;
import kkagong.be.domain.guest.enums.WorkPose;
import lombok.Builder;

@Builder
public record GuestSettings(
    int focusSeconds,
    int shortBreakSeconds,
    int longBreakSeconds,
    boolean autoTransition,
    boolean shareCurrentTask,
    WorkPose preferredWorkPose,
    boolean endSoundEnabled,
    boolean masterMuted,
    boolean shareTodayTasks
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


  public static GuestSettings from(GuestSetting guestSetting) {
    return GuestSettings.builder()
        .focusSeconds(guestSetting.getFocusSeconds())
        .shortBreakSeconds(guestSetting.getShortBreakSeconds())
        .longBreakSeconds(guestSetting.getLongBreakSeconds())
        .autoTransition(guestSetting.isAutoTransition())
        .shareCurrentTask(guestSetting.isShareCurrentTask())
        .preferredWorkPose(guestSetting.getPreferredWorkPose())
        .endSoundEnabled(guestSetting.isEndSoundEnabled())
        .masterMuted(guestSetting.isMasterMuted())
        .shareTodayTasks(guestSetting.isShareTodayTasks())
        .build();
  }

}
