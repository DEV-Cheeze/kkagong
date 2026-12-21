package kkagong.be.domain.guest.service;

import jakarta.transaction.Transactional;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import kkagong.be.domain.guest.dto.GuestProfile;
import kkagong.be.domain.guest.dto.GuestSettings;
import kkagong.be.domain.guest.dto.request.AudioSettingsRequest;
import kkagong.be.domain.guest.dto.request.DisplaySettingsRequest;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.dto.request.MusicSettingsRequest;
import kkagong.be.domain.guest.dto.request.ProfileUpdateRequest;
import kkagong.be.domain.guest.dto.request.SoundSettingsRequest;
import kkagong.be.domain.guest.dto.request.TimerSettingsRequest;
import kkagong.be.domain.guest.dto.response.AudioSettingsResponse;
import kkagong.be.domain.guest.dto.response.DisplaySettingsResponse;
import kkagong.be.domain.guest.dto.response.GuestMeResponse;
import kkagong.be.domain.guest.dto.response.MusicSettingsResponse;
import kkagong.be.domain.guest.dto.response.SoundInfoResponse;
import kkagong.be.domain.guest.dto.response.SoundSettingsResponse;
import kkagong.be.domain.guest.dto.response.TimerSettingsResponse;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.entity.GuestSession;
import kkagong.be.domain.guest.entity.GuestSetting;
import kkagong.be.domain.guest.entity.GuestSoundSetting;
import kkagong.be.domain.guest.entity.id.GuestSoundSettingId;
import kkagong.be.domain.guest.enums.SoundCodes;
import kkagong.be.domain.guest.event.GuestAccessRecorded;
import kkagong.be.domain.guest.event.GuestVisitRecorded;
import kkagong.be.domain.guest.repository.GuestIdentityRepository;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.guest.repository.GuestSessionRepository;
import kkagong.be.domain.guest.repository.GuestSoundSettingRepository;
import kkagong.be.domain.room.event.GuestProfileChanged;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class GuestService {

  private static final ZoneId SEOUL_ZONE = ZoneId.of("Asia/Seoul");

  private final SessionTokenGenerator sessionTokenGenerator;
  private final GuestRepository guestRepository;
  private final GuestIdentityRepository guestIdentityRepository;
  private final GuestSessionRepository guestSessionRepository;
  private final GuestSettingService guestSettingService;
  private final GuestSoundSettingRepository guestSoundSettingRepository;
  private final ApplicationEventPublisher events;

  @Transactional
  public String guestSignUp(GuestSignUpRequest request){
    return guestSignUpWithSession(request).token();
  }

  @Transactional
  public IssuedSession guestSignUpWithSession(GuestSignUpRequest request) {
    return registerGuest(request).session();
  }

  @Transactional
  public RegisteredGuest registerGuest(GuestSignUpRequest request) {
    Guest guest = Guest.create(request.characterType(), request.nickname(), request.drinkType());

    // 쿠키에 발급할 원본 토큰을 만들고 조회용 해시는 첫 세션에만 저장한다.
    String token = sessionTokenGenerator.generate();
    String hash = sessionTokenGenerator.hashForLookup(token);

    // 게스트와 초기 설정, 첫 세션을 같은 트랜잭션에 저장한다.
    guestRepository.save(guest);
    guestSettingService.initialize(guest);
    IssuedSession issued = saveIssuedSession(guest, token, hash);

    // 가입 발급일은 커밋이 성공한 뒤 집계 단계에서 정한다.
    events.publishEvent(new GuestAccessRecorded.Issuance());

    // 신규 게스트의 첫 정상 접속도 IP 저장 대상으로 등록한다.
    publishGuestVisit(guest);
    return new RegisteredGuest(guest.getGuestId(), issued);
  }

  @Transactional
  public IssuedSession issueSessionForLogin(long guestId) {
    // 소셜 재인증에 성공했으면 이전 기한이 지난 계정도 갱신한다. 기존 기기의 세션은 건드리지 않는다.
    LocalDateTime previousVisit = lockPreviousVisit(guestId);
    LocalDateTime now = LocalDateTime.now();
    if (guestRepository.renewLinkedGuestExpiration(guestId, now, now.plusDays(30)) == 0) {
      throw new ErrorException(ErrorCode.UNAUTHORIZED);
    }
    Guest guest = guestRepository.findById(guestId).orElseThrow(() -> new ErrorException(ErrorCode.UNAUTHORIZED));
    String token = sessionTokenGenerator.generate();
    IssuedSession issued = saveIssuedSession(guest, token, sessionTokenGenerator.hashForLookup(token));
    publishRevisit(guest, previousVisit, now);
    return issued;
  }

  private IssuedSession saveIssuedSession(Guest guest, String token, String hash) {
    ZoneId serverZone = ZoneId.systemDefault();
    Instant expiresAt = guest.getExpiresAt().atZone(serverZone).toInstant();
    guestSessionRepository.save(new GuestSession(guest, hash,
        guest.getLastSeenAt().atZone(serverZone).toInstant(), expiresAt));
    return new IssuedSession(token, expiresAt);
  }

  @Transactional
  public VisitRenewal getMeAndRenewVisit(Long guestId, String token) {
    // 잠금 안에서 직전 접속을 읽고 현재 시각으로 정상 접속을 갱신한다.
    LocalDateTime previousVisit = lockPreviousVisit(guestId);
    LocalDateTime now = LocalDateTime.now();
    renewGuestExpiration(guestId, now);

    // 갱신한 행에서 응답에 필요한 프로필·설정과 실제 저장된 만료 시각을 읽는다.
    Guest guest = guestRepository.findById(guestId).orElseThrow(() -> new ErrorException(
        ErrorCode.GUEST_NOT_FOUND));

    ZoneId serverZone = ZoneId.systemDefault();
    Instant expiresAt = guest.getExpiresAt().atZone(serverZone).toInstant();

    // 필터 이후 세션이 만료·폐기됐을 수 있으므로 유효한 요청 세션만 갱신한다.
    String tokenHash = sessionTokenGenerator.hashForLookup(token);
    if (guestSessionRepository.renewActiveExpiration(guestId, tokenHash, Instant.now(), expiresAt) == 0) {
      // 세션을 다시 만들지 않고 방문 갱신도 함께 롤백한다.
      throw new ErrorException(ErrorCode.EXPIRED_TOKEN);
    }

    GuestSetting guestSetting = guest.getGuestSetting();

    GuestSettings guestSettings = GuestSettings.from(guestSetting);
    GuestProfile guestProfile = GuestProfile.from(guest);

    // 방문 갱신에 성공한 본인의 연결 정보를 응답에 포함한다.
    List<String> linkedProviders = guestIdentityRepository.findProvidersByGuestId(guestId);
    publishRevisit(guest, previousVisit, now);
    GuestMeResponse response = new GuestMeResponse(guestProfile, guestSettings,
        guestId.toString(), guestProfile.drinkType().displayName(), linkedProviders);
    return new VisitRenewal(response, expiresAt);
  }

  private LocalDateTime lockPreviousVisit(long guestId) {
    return guestRepository.findLastSeenAtForUpdate(guestId)
        .orElseThrow(() -> new ErrorException(ErrorCode.EXPIRED_TOKEN));
  }

  private void publishRevisit(Guest guest, LocalDateTime previousVisit, LocalDateTime now) {
    // 서울 날짜가 바뀐 첫 요청만 실제 재방문일에 집계한다.
    LocalDate visitDate = toSeoulDate(now);
    if (visitDate.isAfter(toSeoulDate(previousVisit))) {
      events.publishEvent(new GuestAccessRecorded.Revisit(visitDate));
    }
    // 같은 날 다시 방문해도 정상 접속 IP는 새로 수집한다.
    publishGuestVisit(guest);
  }

  private void publishGuestVisit(Guest guest) {
    // 게스트에 저장한 접속 시각을 커밋 후 IP 저장에 그대로 사용한다.
    Instant collectedAt = guest.getLastSeenAt().atZone(ZoneId.systemDefault()).toInstant();
    events.publishEvent(new GuestVisitRecorded(guest.getGuestId(), collectedAt));
  }

  @Transactional
  public void renewGuestExpiration(Long guestId) {
    renewGuestExpiration(guestId, LocalDateTime.now());
  }

  private void renewGuestExpiration(Long guestId, LocalDateTime now) {
    // DB에서 기존 만료와 이번 방문의 30일 기한 중 더 늦은 값으로 갱신한다.
    int renewedCount = guestRepository.renewGuestExpiration(guestId, now, now.plusDays(30));
    if (renewedCount == 0) {
      // 잠금 대기 중 만료되거나 삭제됐다면 재방문을 거부한다.
      throw new ErrorException(ErrorCode.EXPIRED_TOKEN);
    }
  }

  private static LocalDate toSeoulDate(LocalDateTime serverLocalTime) {
    return serverLocalTime.atZone(ZoneId.systemDefault()).withZoneSameInstant(SEOUL_ZONE)
        .toLocalDate();
  }

  @Transactional
  public SoundSettingsResponse updateSoundSettings(Long guestId, SoundCodes code, SoundSettingsRequest request){
    if (!SoundCodes.availableCodes().contains(code)
        || (request.volume() == null && request.enabled() == null)) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    //동시성 제어를 위한 락 획득 (다른 탭에서 동시에 업데이트 할 수 있으므로)
    Guest guest = guestSoundSettingRepository.getGuestForUpdate(guestId).orElseThrow(() -> new ErrorException(ErrorCode.GUEST_NOT_FOUND));

    //DB에 있다면 업데이트, 아니면 insert (더티체킹)
    GuestSoundSettingId id = new GuestSoundSettingId(guestId, code);
    var isExists = guestSoundSettingRepository.findById(id);
    GuestSoundSetting soundSetting = isExists.orElseGet(() -> new GuestSoundSetting(guest, code));

    soundSetting.changeSetting(request.volume(), request.enabled());

    if(isExists.isEmpty()){
      guestSoundSettingRepository.save(soundSetting);
    }

    return new SoundSettingsResponse(code, soundSetting.getVolume(), soundSetting.isEnabled());
  }

  public List<SoundInfoResponse> getSoundInfo(Long guestId){

    List<SoundCodes> availableCodes = SoundCodes.availableCodes();
    Map<SoundCodes, SoundInfoResponse> guestSoundMap = guestSoundSettingRepository
        .findAllByGuestId(guestId, availableCodes)
        .stream()
        .collect(Collectors.toMap(SoundInfoResponse::soundCodes, setting -> setting));

    return availableCodes.stream()
        .map(code -> guestSoundMap.getOrDefault(code, new SoundInfoResponse(code, 50, false)))
        .toList();
  }

  public AudioSettingsResponse updateAudioSettings(Long guestId, AudioSettingsRequest request) {
    if (request.endSoundEnabled() == null && request.masterMuted() == null) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    GuestSetting setting = guestSettingService.updateAudioSettings(guestId, request.endSoundEnabled(),
        request.masterMuted());
    return AudioSettingsResponse.from(setting);
  }

  public MusicSettingsResponse getMusicSettings(Long guestId) {
    return MusicSettingsResponse.from(guestSettingService.getSettings(guestId));
  }

  public MusicSettingsResponse updateMusicSettings(Long guestId, MusicSettingsRequest request) {
    if (request.volume() == null && request.shuffleEnabled() == null
        && request.spatialAudioEnabled() == null) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    GuestSetting setting = guestSettingService.updateMusicSettings(guestId, request.volume(),
        request.shuffleEnabled(), request.spatialAudioEnabled());
    return MusicSettingsResponse.from(setting);
  }

  public TimerSettingsResponse updateTimerSettings(Long guestId, TimerSettingsRequest request) {
    Integer focus = request.requestedFocusSeconds();
    Integer shortBreak = request.requestedShortBreakSeconds();
    Integer longBreak = request.requestedLongBreakSeconds();
    if (focus == null && shortBreak == null && longBreak == null && request.autoTransition() == null) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    GuestSetting setting = guestSettingService.updateTimerSettings(guestId, focus,
        shortBreak, longBreak, request.autoTransition());
    return TimerSettingsResponse.from(setting);
  }

  public DisplaySettingsResponse updateDisplaySettings(Long guestId, DisplaySettingsRequest request) {
    if (request.shareCurrentTask() == null && request.shareTodayTasks() == null) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    GuestSetting setting = guestSettingService.updateTaskSharing(guestId, request.shareCurrentTask(),
        request.shareTodayTasks());
    return new DisplaySettingsResponse(setting.isShareCurrentTask(), setting.isShareTodayTasks());
  }

  @Transactional
  public GuestProfile updateGuestProfile(Long guestId, ProfileUpdateRequest request){

    Guest guest = guestRepository.findById(guestId).orElseThrow(() -> new ErrorException(ErrorCode.GUEST_NOT_FOUND));

    GuestProfile previous = GuestProfile.from(guest);
    guest.updateGuestInfo(request.characterType(), request.nickname(), request.drinkType());
    GuestProfile profile = GuestProfile.from(guest);

    // 공개 필드가 실제로 달라졌을 때만 커밋 후 방 통지를 예약한다.
    if (!previous.equals(profile)) {
      events.publishEvent(new GuestProfileChanged(guestId));
    }
    return profile;
  }

  public record IssuedSession(String token, Instant expiresAt) {
  }

  public record RegisteredGuest(long guestId, IssuedSession session) {
  }

  public record VisitRenewal(GuestMeResponse response, Instant expiresAt) {
  }
}
