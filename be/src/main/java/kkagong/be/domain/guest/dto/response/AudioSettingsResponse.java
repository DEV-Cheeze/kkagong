package kkagong.be.domain.guest.dto.response;

import kkagong.be.domain.guest.entity.GuestSetting;

public record AudioSettingsResponse(
    boolean endSoundEnabled,
    boolean masterMuted
) {

  public static AudioSettingsResponse from(GuestSetting setting) {
    return new AudioSettingsResponse(setting.isEndSoundEnabled(), setting.isMasterMuted());
  }
}
