package kkagong.be.domain.guest.oauth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import kkagong.be.domain.guest.oauth.GuestAuthorizationFlow.LoginBinding;
import kkagong.be.domain.guest.oauth.GuestOAuthCookies.TemporaryCookie;
import kkagong.be.domain.guest.service.AuthService;
import kkagong.be.domain.guest.service.SessionTokenGenerator;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

@RestController
@RequiredArgsConstructor
public class GuestOAuthLoginController {

  public static final String START_PATH = "/api/v1/guests/oauth/" + GuestOAuthProvider.PATH_VARIABLE + "/login";
  public static final String CALLBACK_PATH = START_PATH + "/callback";

  private final GuestOidcClient oidc;
  private final GuestAuthorizationFlow authorizations;
  private final GuestOAuthLoginService logins;
  private final GuestOAuthSignupFlow signups;
  private final AuthService auth;
  private final GuestOAuthCookies cookies;
  private final SessionTokenGenerator tokens;

  @PostMapping(path = START_PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
  public ApiResponse<AuthorizationUrl> start(@PathVariable String provider, HttpServletRequest request,
      HttpServletResponse response) {
    var configured = oidc.configuration(GuestOAuthProvider.fromPath(provider));
    // 게스트 쿠키 없이 시작하므로 제공자별 HttpOnly 쿠키로 로그인 요청을 브라우저에 묶는다.
    String browserToken = tokens.generate();
    String url = authorizations.start(request, new LoginBinding(configured.provider(), tokens.hashForLookup(browserToken)));
    cookies.write(response, configured, TemporaryCookie.LOGIN_FLOW, browserToken, GuestAuthorizationFlow.REQUEST_TTL);
    return ApiResponse.ok(new AuthorizationUrl(url));
  }

  @GetMapping(CALLBACK_PATH)
  public ResponseEntity<ApiResponse<LoginResult>> complete(@PathVariable String provider,
      HttpServletRequest request, HttpServletResponse response,
      @RequestParam String state, @RequestParam(required = false) String code,
      @RequestParam(required = false) String error) {
    var configured = oidc.configuration(GuestOAuthProvider.fromPath(provider));
    String browserToken = cookies.read(request, configured, TemporaryCookie.LOGIN_FLOW);
    if (browserToken == null || browserToken.isBlank()) {
      throw new ErrorException(configured.provider().invalidLogin);
    }

    // 로그인 요청의 제공자와 브라우저가 일치하는지 확인한 뒤 기존 게스트 로그인을 진행한다.
    var binding = new LoginBinding(configured.provider(), tokens.hashForLookup(browserToken));
    var account = authorizations.complete(binding, state, code, error);
    var login = logins.login(account);
    cookies.clear(response, configured, TemporaryCookie.LOGIN_FLOW);

    LoginResult result;
    if (login.isPresent()) {
      // 새 로그인 세션 트랜잭션이 커밋된 뒤 서비스 쿠키를 발급한다.
      var authenticated = login.get();
      cookies.issueGuest(response, configured, authenticated.session());
      result = new LoginResult(LoginStatus.LOGGED_IN, authenticated.guestId());
    } else if (auth.hasActiveSession(cookies.readGuest(request))) {
      // 미연동 계정이라도 유효한 게스트가 있다면 기존 공부 데이터를 이어갈 수 있게 연동으로 보낸다.
      result = new LoginResult(LoginStatus.LINK_REQUIRED, null);
    } else {
      // 브라우저에는 제공자별 일회용 쿠키만 보낸다. 검증된 식별 정보는 서버에 남긴다.
      cookies.write(response, configured, TemporaryCookie.SIGNUP, signups.start(account), GuestOAuthSignupFlow.TICKET_TTL);
      result = new LoginResult(LoginStatus.SIGNUP_REQUIRED, null);
    }
    if (!configured.resultUri().isBlank()) {
      // 프론트로 돌아갈 주소는 서버 설정에서만 읽고, 상태만 전달한다.
      URI location = UriComponentsBuilder.fromUriString(configured.resultUri()).replaceQueryParam("status", result.status())
          .build().encode().toUri();
      return ResponseEntity.status(HttpStatus.SEE_OTHER).location(location).build();
    }
    return ResponseEntity.ok(ApiResponse.ok(result));
  }

  public record AuthorizationUrl(String authorizationUrl) {
  }

  public record LoginResult(LoginStatus status, Long guestId) {
  }

  public enum LoginStatus {
    LOGGED_IN,
    SIGNUP_REQUIRED,
    LINK_REQUIRED
  }
}
