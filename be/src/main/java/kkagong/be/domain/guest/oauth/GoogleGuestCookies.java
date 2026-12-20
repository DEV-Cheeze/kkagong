package kkagong.be.domain.guest.oauth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.time.Instant;
import kkagong.be.domain.guest.service.GuestService.IssuedSession;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

@Component
@ConditionalOnProperty(prefix = "kkagong.oauth.google", name = "enabled", havingValue = "true")
class GoogleGuestCookies {

  private static final String GUEST_COOKIE = "guestId";
  private final boolean secure;

  GoogleGuestCookies(GoogleOidcClient google) {
    // 프록시 뒤에서도 서버에 등록된 콜백 주소를 기준으로 운영 HTTPS 쿠키를 설정한다.
    secure = google.usesSecureLoginCookie();
  }

  String readGuest(HttpServletRequest request) {
    return read(request, GUEST_COOKIE);
  }

  String read(HttpServletRequest request, TemporaryCookie cookie) {
    return read(request, name(cookie));
  }

  void write(HttpServletResponse response, TemporaryCookie cookie, String value, Duration maxAge) {
    write(response, name(cookie), value, maxAge);
  }

  void clear(HttpServletResponse response, TemporaryCookie cookie) {
    write(response, cookie, "", Duration.ZERO);
  }

  void issueGuest(HttpServletResponse response, IssuedSession session) {
    // 로그인·가입에서 모두 DB 세션의 실제 만료 시각부터 쿠키 Max-Age를 계산한다.
    long seconds = Duration.between(Instant.now(), session.expiresAt()).getSeconds();
    write(response, GUEST_COOKIE, session.token(), Duration.ofSeconds(Math.clamp(seconds, 0, Integer.MAX_VALUE)));
  }

  private String name(TemporaryCookie cookie) {
    return secure ? "__Host-" + cookie.name() : cookie.name();
  }

  private static String read(HttpServletRequest request, String name) {
    var cookie = WebUtils.getCookie(request, name);
    return cookie != null ? cookie.getValue() : null;
  }

  private void write(HttpServletResponse response, String name, String value, Duration maxAge) {
    var cookie = ResponseCookie.from(name, value).path("/").httpOnly(true).secure(secure)
        .sameSite("Lax").maxAge(maxAge).build();
    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
  }

  enum TemporaryCookie {
    GOOGLE_LOGIN_FLOW,
    GOOGLE_SIGNUP
  }
}
