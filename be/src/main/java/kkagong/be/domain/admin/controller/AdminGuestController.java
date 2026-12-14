package kkagong.be.domain.admin.controller;

import kkagong.be.domain.admin.dto.response.AdminGuestListResponse;
import kkagong.be.domain.admin.service.AdminGuestService;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/guests")
public class AdminGuestController {

  private final AdminGuestService adminGuests;

  @GetMapping
  public ApiResponse<AdminGuestListResponse> getGuests(
      @RequestParam(name = "nickname", required = false) String nickname,
      @RequestParam(name = "guestId", required = false) Long guestId,
      @RequestParam(name = "page", defaultValue = "0") int page,
      @RequestParam(name = "size", defaultValue = "20") int size) {
    // 관리자에게 검색 조건에 해당하는 목록과 페이지 정보를 함께 반환한다.
    return ApiResponse.ok(adminGuests.getGuests(nickname, guestId, page, size));
  }
}
