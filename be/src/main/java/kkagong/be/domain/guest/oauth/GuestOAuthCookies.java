package kkagong.be.domain.guest.oauth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.time.Instant;
import kkagong.be.domain.guest.service.GuestService.IssuedSession;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

@Component
class GuestOAuthCookies {

  private static final String GUEST_COOKIE = "guestId";

  String readGuest(HttpServletRequest request) {
    return read(request, GUEST_COOKIE);
  }

  String read(HttpServletRequest request, GuestOidcRegistration configured, TemporaryCookie cookie) {
    return read(request, name(configured, cookie));
  }

  void write(HttpServletResponse response, GuestOidcRegistration configured, TemporaryCookie cookie,
      String value, Duration maxAge) {
    write(response, name(configured, cookie), value, maxAge, configured.usesSecureCookie());
  }

  void clear(HttpServletResponse response, GuestOidcRegistration configured, TemporaryCookie cookie) {
    write(response, configured, cookie, "", Duration.ZERO);
  }

  void issueGuest(HttpServletResponse response, GuestOidcRegistration configured, IssuedSession session) {
    // 로그인·가입에서 모두 DB 세션의 실제 만료 시각부터 쿠키 Max-Age를 계산한다.
    long seconds = Duration.between(Instant.now(), session.expiresAt()).getSeconds();
    write(response, GUEST_COOKIE, session.token(), Duration.ofSeconds(Math.clamp(seconds, 0, Integer.MAX_VALUE)),
        configured.usesSecureCookie());
  }

  private static String name(GuestOidcRegistration configured, TemporaryCookie cookie) {
    // 제공자별 쿠키 이름을 사용해 카카오 인증이 진행 중인 구글 인증의 증표를 덮어쓰지 않게 한다.
    String name = configured.provider().name() + "_" + cookie.name();
    return configured.usesSecureCookie() ? "__Host-" + name : name;
  }

  private static String read(HttpServletRequest request, String name) {
    var cookie = WebUtils.getCookie(request, name);
    return cookie != null ? cookie.getValue() : null;
  }

  private void write(HttpServletResponse response, String name, String value, Duration maxAge, boolean secure) {
    var cookie = ResponseCookie.from(name, value).path("/").httpOnly(true).secure(secure)
        .sameSite("Lax").maxAge(maxAge).build();
    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
  }

  enum TemporaryCookie {
    LOGIN_FLOW,
    SIGNUP
  }
}
