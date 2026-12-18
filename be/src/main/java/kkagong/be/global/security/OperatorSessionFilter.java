package kkagong.be.global.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

public class OperatorSessionFilter extends OncePerRequestFilter {

  private final OperatorAccountRepository operatorAccounts;
  private final OperatorSessionRegistry sessions;
  private final SecurityContextLogoutHandler logoutHandler = new SecurityContextLogoutHandler();
  private final AuthenticationEntryPoint authenticationEntryPoint;

  public OperatorSessionFilter(OperatorAccountRepository operatorAccounts,
      OperatorSessionRegistry sessions, HttpSessionSecurityContextRepository contextRepository,
      AuthenticationEntryPoint authenticationEntryPoint) {
    this.operatorAccounts = operatorAccounts;
    this.sessions = sessions;
    this.logoutHandler.setSecurityContextRepository(contextRepository);
    this.authenticationEntryPoint = authenticationEntryPoint;
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
      FilterChain filterChain) throws ServletException, IOException {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null && !isCurrentSession(request, authentication)) {
      // 만료된 운영 세션으로 요청하면 인증과 세션을 정리하고 401을 반환한다.
      logoutHandler.logout(request, response, authentication);
      authenticationEntryPoint.commence(request, response,
          new CredentialsExpiredException("운영자 세션이 만료되었습니다."));
      return;
    }
    filterChain.doFilter(request, response);
  }

  private boolean isCurrentSession(HttpServletRequest request, Authentication authentication) {
    HttpSession session = request.getSession(false);
    if (session == null || !(authentication.getPrincipal() instanceof OperatorPrincipal operator)) {
      return false;
    }

    // 권한 변경과 로그인이 겹쳐 만료 목록에 들어가지 않은 세션도 DB의 현재 버전으로 확인한다.
    SessionInformation registered = sessions.getSessionInformation(session.getId());
    return registered != null && !registered.isExpired()
        && operatorAccounts.existsByOperatorIdAndRoleAndEnabledTrueAndSessionVersion(
            operator.getOperatorId(), operator.getRole(), operator.getSessionVersion());
  }
}
