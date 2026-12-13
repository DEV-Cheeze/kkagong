package kkagong.be.domain.admin.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import kkagong.be.domain.admin.dto.request.AdminLoginRequest;
import kkagong.be.domain.admin.dto.response.AdminCsrfResponse;
import kkagong.be.domain.admin.dto.response.AdminMeResponse;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/auth")
@RequiredArgsConstructor
public class AdminAuthController {

  private static final int MAX_PASSWORD_BYTES = 72;

  private final AuthenticationManager operatorAuthenticationManager;
  private final SessionAuthenticationStrategy operatorSessionAuthenticationStrategy;
  private final HttpSessionSecurityContextRepository operatorSecurityContextRepository;
  private final OperatorAccountRepository operatorAccounts;

  @GetMapping("/csrf")
  public ApiResponse<AdminCsrfResponse> getCsrfToken(CsrfToken csrfToken) {
    // 토큰을 읽으면 임시 세션에 저장되며, 클라이언트는 반환된 헤더 이름으로 토큰을 보낸다.
    return ApiResponse.ok(new AdminCsrfResponse(csrfToken.getHeaderName(), csrfToken.getToken()));
  }

  @PostMapping("/login")
  public ResponseEntity<Void> login(@Valid @RequestBody AdminLoginRequest loginRequest,
      HttpServletRequest request, HttpServletResponse response) {
    String password = loginRequest.password();
    // 최초 관리자 등록에 쓰는 bcrypt의 최대 입력 길이를 적용한다.
    if (password.length() > MAX_PASSWORD_BYTES
        || password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
      throw new ErrorException(ErrorCode.UNAUTHORIZED);
    }

    // 운영자 계정의 저장된 해시와 비밀번호를 비교하고 자격 증명 오류는 같은 응답으로 처리한다.
    Authentication authentication;
    try {
      authentication = operatorAuthenticationManager.authenticate(
          UsernamePasswordAuthenticationToken.unauthenticated(loginRequest.loginId().strip(), password));
    } catch (BadCredentialsException exception) {
      throw new ErrorException(ErrorCode.UNAUTHORIZED);
    }

    // 로그인 전 세션 ID를 교체하고 로그인에 사용한 CSRF 토큰을 폐기한다.
    operatorSessionAuthenticationStrategy.onAuthentication(authentication, request, response);

    // 다음 요청에서도 운영자 인증을 복원할 수 있도록 운영 세션에 저장한다.
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(authentication);
    SecurityContextHolder.setContext(context);
    operatorSecurityContextRepository.saveContext(context, request, response);

    return ResponseEntity.noContent().build();
  }

  @GetMapping("/me")
  public ApiResponse<AdminMeResponse> getMe(@AuthenticationPrincipal UserDetails operator) {
    // 인증된 세션의 로그인 ID로 현재 운영자 계정을 조회한다.
    var account = operatorAccounts.findByLoginId(operator.getUsername())
        .orElseThrow(() -> new ErrorException(ErrorCode.UNAUTHORIZED));

    // 콘솔에서 세션을 복원할 때 필요한 계정 식별자와 역할을 반환한다.
    return ApiResponse.ok(new AdminMeResponse(account.getOperatorId(), account.getRole()));
  }
}
