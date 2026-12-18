package kkagong.be.domain.guest.controller;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import kkagong.be.domain.guest.dto.GuestProfile;
import kkagong.be.domain.guest.dto.request.AudioSettingsRequest;
import kkagong.be.domain.guest.dto.request.DisplaySettingsRequest;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.dto.request.MusicSettingsRequest;
import kkagong.be.domain.guest.dto.request.ProfileUpdateRequest;
import kkagong.be.domain.guest.dto.request.SoundSettingsRequest;
import kkagong.be.domain.guest.dto.request.TimerSettingsRequest;
import kkagong.be.domain.guest.dto.response.AudioSettingsResponse;
import kkagong.be.domain.guest.dto.response.DisplaySettingsResponse;
import kkagong.be.domain.guest.dto.response.FocusHistoryResponse;
import kkagong.be.domain.guest.dto.response.FocusSummaryResponse;
import kkagong.be.domain.guest.dto.response.GuestMeResponse;
import kkagong.be.domain.guest.dto.response.MusicSettingsResponse;
import kkagong.be.domain.guest.dto.response.SoundInfoResponse;
import kkagong.be.domain.guest.dto.response.SoundSettingsResponse;
import kkagong.be.domain.guest.dto.response.TimerSettingsResponse;
import kkagong.be.domain.guest.enums.SoundCodes;
import kkagong.be.domain.guest.service.FocusSummaryService;
import kkagong.be.domain.guest.service.GuestDeletionService;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/guests")
public class GuestController {

  private static final String GUEST_TOKEN_COOKIE_NAME = "guestId";
  private static final int GUEST_TOKEN_COOKIE_MAX_AGE_SECONDS = 30 * 24 * 60 * 60;

  private final GuestService guestService;
  private final FocusSummaryService focusSummaryService;
  private final GuestDeletionService guestDeletionService;

  @PostMapping("/signup")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void guestSignUp(
      HttpServletResponse response,
      @RequestBody @Valid GuestSignUpRequest request) {

    String token = guestService.guestSignUp(request);
    addGuestCookie(response, token, GUEST_TOKEN_COOKIE_MAX_AGE_SECONDS);
  }

  @PostMapping("/me")
  public ApiResponse<GuestMeResponse> me(
      @AuthenticationPrincipal Long guestId,
      @CookieValue(name = GUEST_TOKEN_COOKIE_NAME, required = false) String token,
      HttpServletResponse response) {

    // 방문 갱신 트랜잭션이 커밋된 뒤 최종 만료 시각까지 남은 초를 계산한다.
    var renewal = guestService.getMeAndRenewVisit(guestId);
    long remainingSeconds = Duration.between(Instant.now(), renewal.expiresAt()).getSeconds();
    // 서블릿 쿠키가 표현할 수 있는 Max-Age 범위에서 기존 토큰을 다시 발급한다.
    int maxAgeSeconds = Math.clamp(remainingSeconds, 0, Integer.MAX_VALUE);
    addGuestCookie(response, token, maxAgeSeconds);
    return ApiResponse.ok(renewal.response());
  }

  @DeleteMapping("/me")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteMe(@AuthenticationPrincipal Long guestId, HttpServletResponse response) {
    // 쿠키 인증으로 확인된 본인 ID로 삭제 트랜잭션을 실행한다.
    if (!guestDeletionService.deleteGuest(guestId)) {
      // 인증 이후 이미 삭제된 게스트는 공통 인증 오류로 응답한다.
      throw new ErrorException(ErrorCode.UNAUTHORIZED);
    }

    // 삭제 커밋이 완료되면 기존 쿠키와 같은 경로에서 만료시키고 빈 204를 반환한다.
    addGuestCookie(response, "", 0);
  }

  @GetMapping("/me/focus-summary")
  public ApiResponse<FocusSummaryResponse> getFocusSummary(
      @AuthenticationPrincipal Long guestId) {

    FocusSummaryResponse response = focusSummaryService.getSummary(guestId);
    return ApiResponse.ok(response);
  }

  @GetMapping("/me/focus-history")
  public ApiResponse<FocusHistoryResponse> getFocusHistory(
      @AuthenticationPrincipal Long guestId,
      @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
      LocalDate from,
      @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
      LocalDate to) {
    return ApiResponse.ok(focusSummaryService.getHistory(guestId, from, to));
  }

  @PatchMapping("/me/profile")
  public ApiResponse<GuestProfile> updateProfile(
      @AuthenticationPrincipal Long guestId,
      @RequestBody @Valid ProfileUpdateRequest request
  ){

    GuestProfile response = guestService.updateGuestProfile(guestId, request);

    return ApiResponse.ok(response);
  }

  @PatchMapping("/me/sound-settings/{soundCode}")
  public ApiResponse<SoundSettingsResponse> soundSettings(
      @AuthenticationPrincipal Long guestId,
      @PathVariable SoundCodes soundCode,
      @RequestBody @Valid SoundSettingsRequest request) {

    SoundSettingsResponse response = guestService.updateSoundSettings(guestId, soundCode, request);

    return ApiResponse.ok(response);
  }

  @GetMapping("/me/sound-settings")
  public ApiResponse<List<SoundInfoResponse>> soundSettings(
      @AuthenticationPrincipal Long guestId) {

    List<SoundInfoResponse> response = guestService.getSoundInfo(guestId);

    return ApiResponse.ok(response);
  }

  @PatchMapping("/me/audio-settings")
  public ApiResponse<AudioSettingsResponse> updateAudioSettings(
      @AuthenticationPrincipal Long guestId,
      @RequestBody AudioSettingsRequest request) {
    return ApiResponse.ok(guestService.updateAudioSettings(guestId, request));
  }

  @GetMapping("/me/music-settings")
  public ApiResponse<MusicSettingsResponse> getMusicSettings(
      @AuthenticationPrincipal Long guestId) {
    return ApiResponse.ok(guestService.getMusicSettings(guestId));
  }

  @PatchMapping("/me/music-settings")
  public ApiResponse<MusicSettingsResponse> updateMusicSettings(
      @AuthenticationPrincipal Long guestId,
      @RequestBody @Valid MusicSettingsRequest request) {
    return ApiResponse.ok(guestService.updateMusicSettings(guestId, request));
  }

  @PatchMapping("/me/timer-settings")
  public ApiResponse<TimerSettingsResponse> updateTimerSettings(
      @AuthenticationPrincipal Long guestId,
      @RequestBody @Valid TimerSettingsRequest request) {

    // 쿠키로 인증된 게스트의 타이머 설정을 변경한다.
    TimerSettingsResponse response = guestService.updateTimerSettings(guestId, request);
    return ApiResponse.ok(response);
  }

  @PatchMapping("/me/display-settings")
  public ApiResponse<DisplaySettingsResponse> updateDisplaySettings(
      @AuthenticationPrincipal Long guestId,
      @RequestBody @Valid DisplaySettingsRequest request) {

    // 쿠키로 인증된 게스트의 공개 여부를 변경하고 저장된 설정값을 반환한다.
    return ApiResponse.ok(guestService.updateDisplaySettings(guestId, request));
  }



  private void addGuestCookie(HttpServletResponse response, String token, int maxAgeSeconds) {
    Cookie cookie = new Cookie(GUEST_TOKEN_COOKIE_NAME, token);
    cookie.setMaxAge(maxAgeSeconds);
    cookie.setPath("/");
    cookie.setHttpOnly(true);
    cookie.setSecure(true);
    cookie.setAttribute("SameSite", "Lax");

    response.addCookie(cookie);
  }
}
