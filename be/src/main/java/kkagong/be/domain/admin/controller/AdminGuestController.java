package kkagong.be.domain.admin.controller;

import jakarta.validation.Valid;
import kkagong.be.domain.admin.dto.request.AdminGuestDeletionRequest;
import kkagong.be.domain.admin.dto.request.AdminGuestIpRevealRequest;
import kkagong.be.domain.admin.dto.request.AdminGuestNicknameRequest;
import kkagong.be.domain.admin.dto.request.AdminGuestNicknameResetRequest;
import kkagong.be.domain.admin.dto.request.AdminGuestRetentionRequest;
import kkagong.be.domain.admin.dto.request.AdminGuestSanctionReleaseRequest;
import kkagong.be.domain.admin.dto.request.AdminGuestSanctionRequest;
import kkagong.be.domain.admin.dto.response.AdminGuestDetailResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestIpRevealResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestListResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestNicknameResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestRetentionResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestSanctionReleaseResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestSanctionResponse;
import kkagong.be.domain.admin.service.AdminGuestDeletionService;
import kkagong.be.domain.admin.service.AdminGuestSanctionService;
import kkagong.be.domain.admin.service.AdminGuestService;
import kkagong.be.domain.admin.service.GuestAccessIpRevealService;
import kkagong.be.domain.admin.service.GuestNicknameService;
import kkagong.be.domain.admin.service.GuestRetentionService;
import kkagong.be.domain.sanction.enums.GuestAccessScope;
import kkagong.be.global.response.ApiResponse;
import kkagong.be.global.security.OperatorPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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
@RequestMapping("/api/v1/admin/guests")
public class AdminGuestController {

  private final AdminGuestService adminGuests;
  private final AdminGuestDeletionService guestDeletion;
  private final GuestRetentionService guestRetention;
  private final GuestNicknameService guestNicknames;
  private final GuestAccessIpRevealService guestAccessIps;
  private final AdminGuestSanctionService guestSanctions;

  @GetMapping
  public ApiResponse<AdminGuestListResponse> getGuests(
      @RequestParam(name = "nickname", required = false) String nickname,
      @RequestParam(name = "guestId", required = false) Long guestId,
      @RequestParam(name = "hasInquiry", required = false) Boolean hasInquiry,
      @RequestParam(name = "sanctionStatus", required = false) GuestAccessScope sanctionStatus,
      @RequestParam(name = "page", defaultValue = "0") int page,
      @RequestParam(name = "size", defaultValue = "20") int size) {
    // 관리자에게 검색 조건에 해당하는 목록과 페이지 정보를 함께 반환한다.
    return ApiResponse.ok(adminGuests.getGuests(nickname, guestId, hasInquiry, sanctionStatus, page, size));
  }

  @GetMapping("/{guestId}")
  public ApiResponse<AdminGuestDetailResponse> getGuestDetail(@PathVariable("guestId") Long guestId) {
    // 관리자 세션으로 확인한 요청에 해당 게스트의 상세 정보를 반환한다.
    return ApiResponse.ok(adminGuests.getGuestDetail(guestId));
  }

  @DeleteMapping("/{guestId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteGuest(@AuthenticationPrincipal OperatorPrincipal administrator,
      @PathVariable("guestId") long guestId, @Valid @RequestBody AdminGuestDeletionRequest request) {
    // 인증된 관리자와 검증한 사유로 삭제를 수행하고, 삭제·감사가 커밋된 후 204를 반환한다.
    guestDeletion.deleteGuest(guestId, administrator.getOperatorId(), administrator.getRole(),
        administrator.getSessionVersion(), request.reason());
  }

  @PostMapping("/{guestId}/last-access-ip/reveal")
  public ResponseEntity<ApiResponse<AdminGuestIpRevealResponse>> revealLastAccessIp(
      @AuthenticationPrincipal OperatorPrincipal administrator,
      @PathVariable("guestId") Long guestId, @Valid @RequestBody AdminGuestIpRevealRequest request) {
    // 인증된 운영자 정보와 검증한 열람 사유로 유효한 IP를 조회하고 감사 이력을 저장한다.
    var accessIp = guestAccessIps.reveal(administrator.getOperatorId(), administrator.getRole(),
        guestId, request.reason());

    // 감사 이력 커밋이 끝나면 원본 IP가 캐시에 남지 않도록 응답한다.
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(accessIp));
  }

  @PatchMapping("/{guestId}/retention")
  public ApiResponse<AdminGuestRetentionResponse> extendRetention(
      @AuthenticationPrincipal OperatorPrincipal administrator,
      @PathVariable("guestId") Long guestId, @Valid @RequestBody AdminGuestRetentionRequest request) {
    // 감사 이력에 남길 운영자 ID와 역할은 인증된 운영 세션에서 가져온다.
    return ApiResponse.ok(guestRetention.extendRetention(administrator.getOperatorId(),
        administrator.getRole(), guestId, request.expiresAt(), request.reason()));
  }

  @PatchMapping("/{guestId}/nickname")
  public ApiResponse<AdminGuestNicknameResponse> changeNickname(
      @AuthenticationPrincipal OperatorPrincipal administrator,
      @PathVariable("guestId") Long guestId, @Valid @RequestBody AdminGuestNicknameRequest request) {
    // 감사 이력에 남길 운영자 정보는 인증된 운영 세션에서 가져온다.
    return ApiResponse.ok(guestNicknames.changeNickname(administrator.getOperatorId(),
        administrator.getRole(), guestId, request.nickname(), request.reason()));
  }

  @PostMapping("/{guestId}/nickname/reset")
  public ApiResponse<AdminGuestNicknameResponse> resetNickname(
      @AuthenticationPrincipal OperatorPrincipal administrator,
      @PathVariable("guestId") Long guestId,
      @Valid @RequestBody AdminGuestNicknameResetRequest request) {
    // 초기화 사유를 받아 게스트에 서버의 기본 닉네임을 적용한다.
    return ApiResponse.ok(guestNicknames.resetNickname(administrator.getOperatorId(),
        administrator.getRole(), guestId, request.reason()));
  }

  @PostMapping("/{guestId}/sanctions")
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<AdminGuestSanctionResponse> applySanction(@AuthenticationPrincipal OperatorPrincipal operator,
      @PathVariable("guestId") long guestId, @Valid @RequestBody AdminGuestSanctionRequest request) {
    // 운영 세션에서 조치 실행자를 가져와 제재와 감사 이력이 함께 저장된 결과를 반환한다.
    return ApiResponse.create(guestSanctions.apply(guestId, operator.getOperatorId(), operator.getRole(),
        operator.getSessionVersion(), request));
  }

  @PostMapping("/{guestId}/sanctions/{sanctionId}/release")
  public ApiResponse<AdminGuestSanctionReleaseResponse> releaseSanction(
      @AuthenticationPrincipal OperatorPrincipal administrator, @PathVariable("guestId") long guestId,
      @PathVariable("sanctionId") long sanctionId, @Valid @RequestBody AdminGuestSanctionReleaseRequest request) {
    // 세션에서 운영자를 확인하고 해제와 감사 이력의 커밋이 완료된 결과를 반환한다.
    return ApiResponse.ok(guestSanctions.release(guestId, sanctionId, administrator.getOperatorId(),
        administrator.getRole(), administrator.getSessionVersion(), request));
  }
}
