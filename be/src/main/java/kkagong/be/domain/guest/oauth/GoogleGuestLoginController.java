package kkagong.be.domain.guest.oauth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import kkagong.be.domain.guest.oauth.GoogleAuthorizationFlow.LoginBinding;
import kkagong.be.domain.guest.oauth.GoogleGuestLoginService.Login;
import kkagong.be.domain.guest.service.SessionTokenGenerator;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.response.ApiResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.WebUtils;

@RestController
@ConditionalOnProperty(prefix = "kkagong.oauth.google", name = "enabled", havingValue = "true")
public class GoogleGuestLoginController {

  public static final String START_PATH = "/api/v1/guests/oauth/google/login";
  public static final String CALLBACK_PATH = START_PATH + "/callback";

  private final GoogleAuthorizationFlow authorizations;
  private final GoogleGuestLoginService logins;
  private final SessionTokenGenerator tokens;
  private final boolean secureCookie;
  private final String browserCookieName;
  private final String resultUri;

  GoogleGuestLoginController(GoogleAuthorizationFlow authorizations, GoogleGuestLoginService logins,
      SessionTokenGenerator tokens, GoogleOidcClient google,
      @Value("${kkagong.oauth.google.login-result-uri:}") String resultUri) {
    this.authorizations = authorizations;
    this.logins = logins;
    this.tokens = tokens;
    // 프록시 뒤에서도 서버에 등록된 콜백 주소를 기준으로 운영 HTTPS 쿠키를 설정한다.
    secureCookie = google.usesSecureLoginCookie();
    browserCookieName = secureCookie ? "__Host-GOOGLE_LOGIN_FLOW" : "GOOGLE_LOGIN_FLOW";
    this.resultUri = resultUri;
  }

  @PostMapping(path = START_PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
  public ApiResponse<AuthorizationUrl> start(HttpServletRequest request, HttpServletResponse response) {
    // 게스트 쿠키 없이 시작하므로 별도의 HttpOnly 쿠키로 구글 로그인 요청을 브라우저에 묶는다.
    String browserToken = tokens.generate();
    String url = authorizations.start(request, new LoginBinding(tokens.hashForLookup(browserToken)));
    addCookie(response, browserCookieName, browserToken, GoogleAuthorizationFlow.REQUEST_TTL);
    return ApiResponse.ok(new AuthorizationUrl(url));
  }

  @GetMapping(CALLBACK_PATH)
  public ResponseEntity<ApiResponse<LoginResult>> complete(HttpServletRequest request, HttpServletResponse response,
      @RequestParam String state, @RequestParam(required = false) String code,
      @RequestParam(required = false) String error) {
    var browserCookie = WebUtils.getCookie(request, browserCookieName);
    if (browserCookie == null || browserCookie.getValue().isBlank()) {
      throw new ErrorException(ErrorCode.INVALID_GOOGLE_LOGIN_REQUEST);
    }

    // 같은 브라우저에서 돌아왔는지 확인한 뒤 구글 계정 검증과 기존 게스트 로그인을 진행한다.
    var binding = new LoginBinding(tokens.hashForLookup(browserCookie.getValue()));
    var account = authorizations.complete(binding, state, code, error);
    var login = logins.login(account);
    addCookie(response, browserCookieName, "", Duration.ZERO);

    // 새 로그인 세션이 커밋된 뒤에만 게스트 쿠키를 발급한다. 미연동 계정은 가입 필요 상태를 전달한다.
    login.ifPresent(value -> issueGuestCookie(response, value));
    LoginResult result = login.map(value -> new LoginResult(LoginStatus.LOGGED_IN, value.guestId()))
        .orElseGet(() -> new LoginResult(LoginStatus.SIGNUP_REQUIRED, null));
    if (!resultUri.isBlank()) {
      // 프론트로 돌아갈 주소는 서버 설정에서만 읽고, 상태만 전달한다.
      URI location = UriComponentsBuilder.fromUriString(resultUri).replaceQueryParam("status", result.status())
          .build().encode().toUri();
      return ResponseEntity.status(HttpStatus.SEE_OTHER).location(location).build();
    }
    return ResponseEntity.ok(ApiResponse.ok(result));
  }

  private void issueGuestCookie(HttpServletResponse response, Login login) {
    var session = login.session();
    long seconds = Duration.between(Instant.now(), session.expiresAt()).getSeconds();
    addCookie(response, "guestId", session.token(), Duration.ofSeconds(Math.clamp(seconds, 0, Integer.MAX_VALUE)));
  }

  private void addCookie(HttpServletResponse response, String name, String value, Duration maxAge) {
    var cookie = ResponseCookie.from(name, value).path("/").httpOnly(true).secure(secureCookie)
        .sameSite("Lax").maxAge(maxAge).build();
    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
  }

  public record AuthorizationUrl(String authorizationUrl) {
  }

  public record LoginResult(LoginStatus status, Long guestId) {
  }

  public enum LoginStatus {
    LOGGED_IN,
    SIGNUP_REQUIRED
  }
}
