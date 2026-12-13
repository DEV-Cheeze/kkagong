package kkagong.be.domain.admin.controller;

import kkagong.be.domain.admin.dto.request.ManagerInvitationAcceptRequest;
import kkagong.be.domain.admin.dto.response.AdminCsrfResponse;
import kkagong.be.domain.admin.dto.response.ManagerInvitationResponse;
import kkagong.be.domain.admin.service.ManagerInvitationService;
import kkagong.be.global.response.ApiResponse;
import kkagong.be.global.security.OperatorPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ManagerInvitationController {

  private final ManagerInvitationService invitations;

  @PostMapping("/api/v1/admin/guests/{guestId}/manager-invitations")
  public ResponseEntity<ApiResponse<ManagerInvitationResponse>> issue(
      @AuthenticationPrincipal OperatorPrincipal administrator, @PathVariable Long guestId) {
    // 원본 코드는 관리자에게 발급 응답으로 전달하고 응답 캐시는 막는다.
    var invitation = invitations.issue(administrator.getOperatorId(), administrator.getRole(), guestId);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(ApiResponse.ok(invitation));
  }

  @GetMapping("/api/v1/guests/me/manager-activation/csrf")
  public ResponseEntity<ApiResponse<AdminCsrfResponse>> getActivationCsrfToken(CsrfToken csrfToken) {
    // 게스트가 초대를 수락할 때 보낼 CSRF 헤더와 토큰을 제공한다.
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(ApiResponse.ok(new AdminCsrfResponse(csrfToken.getHeaderName(), csrfToken.getToken())));
  }

  @PostMapping(path = "/api/v1/guests/me/manager-activation",
      consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Void> accept(@AuthenticationPrincipal Long guestId,
      @RequestBody ManagerInvitationAcceptRequest request) {
    // 요청 본문과 독립적으로 게스트 인증이 확인한 ID를 전달한다.
    invitations.accept(guestId, request);
    return ResponseEntity.noContent().build();
  }
}
