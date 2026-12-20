package kkagong.be.global.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import kkagong.be.domain.guest.service.AuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

@RequiredArgsConstructor
public class GuestAuthenticationFilter extends OncePerRequestFilter {

  private static final String GUEST_TOKEN_COOKIE_NAME = "guestId";
  private static final RequestMatcher STOMP_HANDSHAKE = PathPatternRequestMatcher.withDefaults()
      .matcher(HttpMethod.GET, "/ws-stomp");
  private final AuthService authService;
  private final RequestMatcher excludedRequest = PathPatternRequestMatcher.withDefaults()
      .matcher(HttpMethod.POST, "/api/v1/guests/signup");


  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) throws ServletException {
    return excludedRequest.matches(request);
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

    // 일반 HTTP는 세션 테이블을 사용한다. STOMP 핸드셰이크는 연결별 인증 전환 전까지 기존 조회를 사용한다.
    Long id = STOMP_HANDSHAKE.matches(request)
        ? authService.validateToken(token)
        : authService.validateHttpSession(token);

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
