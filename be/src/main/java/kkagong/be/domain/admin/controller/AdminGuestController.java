package kkagong.be.domain.admin.controller;

import jakarta.validation.Valid;
import kkagong.be.domain.admin.dto.request.AdminGuestRetentionRequest;
import kkagong.be.domain.admin.dto.response.AdminGuestDetailResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestListResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestRetentionResponse;
import kkagong.be.domain.admin.service.AdminGuestService;
import kkagong.be.domain.admin.service.GuestRetentionService;
import kkagong.be.global.response.ApiResponse;
import kkagong.be.global.security.OperatorPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/guests")
public class AdminGuestController {

  private final AdminGuestService adminGuests;
  private final GuestRetentionService guestRetention;

  @GetMapping
  public ApiResponse<AdminGuestListResponse> getGuests(
      @RequestParam(name = "nickname", required = false) String nickname,
      @RequestParam(name = "guestId", required = false) Long guestId,
      @RequestParam(name = "page", defaultValue = "0") int page,
      @RequestParam(name = "size", defaultValue = "20") int size) {
    // 관리자에게 검색 조건에 해당하는 목록과 페이지 정보를 함께 반환한다.
    return ApiResponse.ok(adminGuests.getGuests(nickname, guestId, page, size));
  }

  @GetMapping("/{guestId}")
  public ApiResponse<AdminGuestDetailResponse> getGuestDetail(@PathVariable("guestId") Long guestId) {
    // 관리자 세션으로 확인한 요청에 해당 게스트의 상세 정보를 반환한다.
    return ApiResponse.ok(adminGuests.getGuestDetail(guestId));
  }

  @PatchMapping("/{guestId}/retention")
  public ApiResponse<AdminGuestRetentionResponse> extendRetention(
      @AuthenticationPrincipal OperatorPrincipal administrator,
      @PathVariable("guestId") Long guestId, @Valid @RequestBody AdminGuestRetentionRequest request) {
    // 감사 이력에 남길 운영자 ID와 역할은 인증된 운영 세션에서 가져온다.
    return ApiResponse.ok(guestRetention.extendRetention(administrator.getOperatorId(),
        administrator.getRole(), guestId, request.expiresAt(), request.reason()));
  }
}
