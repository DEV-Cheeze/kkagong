package kkagong.be.domain.guest.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import kkagong.be.domain.guest.enums.WorkPose;
import kkagong.be.global.entity.BaseEntity;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "guest_setting")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GuestSetting extends BaseEntity {

  @Id
  @Column(name = "guest_id")
  private Long guestId;

  @MapsId
  @OneToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "guest_id")
  private Guest guest;

  @Column(name = "focus_seconds", nullable = false)
  private int focusSeconds = 25 * 60;

  @Column(name = "short_break_seconds", nullable = false)
  private int shortBreakSeconds = 5 * 60;

  @Column(name = "long_break_seconds", nullable = false)
  private int longBreakSeconds = 15 * 60;

  @Column(name = "auto_transition", nullable = false)
  private boolean autoTransition = true;

  @Column(name = "share_current_task", nullable = false)
  private boolean shareCurrentTask = true;

  @Column(name = "share_today_tasks", nullable = false)
  private boolean shareTodayTasks = true;

  @Column(name = "preferred_work_pose", nullable = false)
  @Enumerated(EnumType.STRING)
  private WorkPose preferredWorkPose = WorkPose.TYPING;

  @Column(name = "end_sound_enabled", nullable = false)
  private boolean endSoundEnabled = true;

  @Column(name = "master_muted", nullable = false)
  private boolean masterMuted = false;

  @Column(name = "music_volume", nullable = false)
  private int musicVolume = 50;

  @Column(name = "music_shuffle_enabled", nullable = false)
  private boolean musicShuffleEnabled = false;

  @Column(name = "music_spatial_audio_enabled", nullable = false)
  private boolean musicSpatialAudioEnabled = false;

  public GuestSetting(Guest guest) {
    this.guest = guest;
  }

  public void changeTaskSharing(Boolean shareCurrentTask, Boolean shareTodayTasks) {
    if (shareCurrentTask != null) {
      this.shareCurrentTask = shareCurrentTask;
    }
    if (shareTodayTasks != null) {
      this.shareTodayTasks = shareTodayTasks;
    }
  }

  public void changeAudioSettings(Boolean endSoundEnabled, Boolean masterMuted) {
    this.endSoundEnabled = endSoundEnabled == null ? this.endSoundEnabled : endSoundEnabled;
    this.masterMuted = masterMuted == null ? this.masterMuted : masterMuted;
  }

  public void changeMusicSettings(Integer volume, Boolean shuffleEnabled,
      Boolean spatialAudioEnabled) {
    if (volume != null && (volume < 0 || volume > 100)) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    this.musicVolume = volume == null ? this.musicVolume : volume;
    this.musicShuffleEnabled = shuffleEnabled == null ? this.musicShuffleEnabled : shuffleEnabled;
    this.musicSpatialAudioEnabled =
        spatialAudioEnabled == null ? this.musicSpatialAudioEnabled : spatialAudioEnabled;
  }

  public void changeTimerSettings(Integer focusSeconds, Integer shortBreakSeconds,
      Integer longBreakSeconds, Boolean autoTransition) {
    // 요청에 포함된 값과 기존 값을 합쳐 실제로 저장될 세 길이를 계산한다.
    int nextFocus = focusSeconds == null ? this.focusSeconds : focusSeconds;
    int nextShortBreak = shortBreakSeconds == null ? this.shortBreakSeconds : shortBreakSeconds;
    int nextLongBreak = longBreakSeconds == null ? this.longBreakSeconds : longBreakSeconds;

    // 최종 조합이 유효할 때만 설정을 변경한다.
    if (nextShortBreak < 60 || nextShortBreak > nextLongBreak || nextLongBreak > nextFocus
        || nextFocus > 180 * 60) {
      throw new ErrorException(ErrorCode.INVALID_TIMER_SETTINGS);
    }

    this.focusSeconds = nextFocus;
    this.shortBreakSeconds = nextShortBreak;
    this.longBreakSeconds = nextLongBreak;
    if (autoTransition != null) {
      this.autoTransition = autoTransition;
    }
  }

}
