package kkagong.be.domain.admin.controller;

import jakarta.validation.Valid;
import kkagong.be.domain.admin.dto.request.AdminGuestRoleRequest;
import kkagong.be.domain.admin.dto.response.AdminGuestRoleResponse;
import kkagong.be.domain.admin.service.OperatorRoleService;
import kkagong.be.global.response.ApiResponse;
import kkagong.be.global.security.OperatorPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/guests")
public class AdminGuestRoleController {

  private final OperatorRoleService operatorRoles;

  @PatchMapping("/{guestId}/role")
  public ApiResponse<AdminGuestRoleResponse> changeRole(
      @AuthenticationPrincipal OperatorPrincipal administrator,
      @PathVariable Long guestId, @Valid @RequestBody AdminGuestRoleRequest request) {
    // 감사 기록에 남는 실행자는 인증된 운영 세션에서 가져온다.
    return ApiResponse.ok(operatorRoles.changeRole(administrator.getOperatorId(),
        administrator.getRole(), guestId, request.role(), request.reason()));
  }
}
