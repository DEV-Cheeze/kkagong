package kkagong.be.domain.admin.controller;

import kkagong.be.domain.admin.dto.response.AdminGuestSanctionHistoryResponse;
import kkagong.be.domain.admin.service.AdminGuestSanctionService;
import kkagong.be.global.response.ApiResponse;
import kkagong.be.global.security.OperatorPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/sanctions")
public class AdminGuestSanctionHistoryController {

  private final AdminGuestSanctionService guestSanctions;

  @GetMapping("/history")
  public ResponseEntity<ApiResponse<AdminGuestSanctionHistoryResponse>> getHistory(
      @AuthenticationPrincipal OperatorPrincipal administrator,
      @RequestParam(name = "guestId", required = false) Long guestId,
      @RequestParam(name = "reportId", required = false) Long reportId,
      @RequestParam(name = "page", defaultValue = "0") int page,
      @RequestParam(name = "size", defaultValue = "20") int size) {
    // 사유가 포함된 제재 이력은 관리자 세션으로 조회하고 응답 캐시를 막는다.
    var history = guestSanctions.getHistory(administrator.getRole(), guestId, reportId, page, size);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(history));
  }
}
