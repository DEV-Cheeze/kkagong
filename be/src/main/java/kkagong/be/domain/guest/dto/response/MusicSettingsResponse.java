package kkagong.be.domain.guest.dto.response;

import kkagong.be.domain.guest.entity.GuestSetting;

public record MusicSettingsResponse(
    int volume,
    boolean shuffleEnabled,
    boolean spatialAudioEnabled
) {

  public static MusicSettingsResponse from(GuestSetting setting) {
    return new MusicSettingsResponse(setting.getMusicVolume(), setting.isMusicShuffleEnabled(),
        setting.isMusicSpatialAudioEnabled());
  }
}
