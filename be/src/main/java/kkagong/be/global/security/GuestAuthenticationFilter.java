package kkagong.be.global.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import kkagong.be.domain.guest.oauth.GoogleGuestLinkController;
import kkagong.be.domain.guest.oauth.GoogleGuestLoginController;
import kkagong.be.domain.guest.oauth.GoogleGuestSignupController;
import kkagong.be.domain.guest.service.AuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

@RequiredArgsConstructor
public class GuestAuthenticationFilter extends OncePerRequestFilter {

  public static final String GUEST_SESSION_ID_ATTRIBUTE = "kkagong.be.global.security.GuestAuthenticationFilter.sessionId";
  private static final String GUEST_TOKEN_COOKIE_NAME = "guestId";
  private static final PathPatternRequestMatcher.Builder PATHS = PathPatternRequestMatcher.withDefaults();
  private static final RequestMatcher SESSION_ID_REQUIRED = new OrRequestMatcher(
      PATHS.matcher(HttpMethod.GET, "/ws-stomp"),
      PATHS.matcher(HttpMethod.POST, GoogleGuestLinkController.START_PATH),
      PATHS.matcher(HttpMethod.GET, GoogleGuestLinkController.CALLBACK_PATH));
  private final AuthService authService;
  private static final RequestMatcher COOKIE_INDEPENDENT = new OrRequestMatcher(
      PATHS.matcher(HttpMethod.POST, "/api/v1/guests/signup"),
      PATHS.matcher(HttpMethod.POST, GoogleGuestLoginController.START_PATH),
      PATHS.matcher(HttpMethod.POST, GoogleGuestSignupController.SIGNUP_PATH),
      PATHS.matcher(HttpMethod.GET, GoogleGuestLoginController.CALLBACK_PATH));


  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) throws ServletException {
    // 가입과 소셜 로그인은 이전 쿠키가 만료돼도 진행할 수 있다. 필요한 기존 세션 확인은 소셜 흐름에서 한다.
    return COOKIE_INDEPENDENT.matches(request);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request,
      HttpServletResponse response,
      FilterChain filterChain) throws ServletException, IOException {
    String token = extractToken(request);

    if (token == null ||  token.isBlank()) {
      filterChain.doFilter(request, response);
      return;
    }

    Long id;
    if (SESSION_ID_REQUIRED.matches(request)) {
      // 연결 등록과 OAuth 콜백에서는 검증된 로그인 세션 ID로 같은 쿠키 세션을 식별한다.
      var session = authService.validateSession(token);
      request.setAttribute(GUEST_SESSION_ID_ATTRIBUTE, session.sessionId());
      id = session.guestId();
    } else {
      id = authService.validateHttpSession(token);
    }

    // 검증된 게스트 ID를 기존 인증 주체로 전달해 컨트롤러에서 그대로 사용한다.
    UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(id, null, List.of(new SimpleGrantedAuthority("USER")));
    SecurityContextHolder.getContext().setAuthentication(authToken);

    filterChain.doFilter(request, response);
  }

  private String extractToken(HttpServletRequest request) { //토큰 추출
    Cookie[] cookies = request.getCookies();
    if (cookies == null) {
      return null;
    }

    for (Cookie cookie : cookies) {
      if (GUEST_TOKEN_COOKIE_NAME.equals(cookie.getName())) {
        return cookie.getValue();
      }
    }
    return null;
  }
}
