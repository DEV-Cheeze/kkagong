package kkagong.be.domain.guest.oauth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.oauth.GuestOAuthCookies.TemporaryCookie;
import kkagong.be.domain.guest.service.AuthService;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class GuestOAuthSignupController {

  public static final String SIGNUP_PATH = "/api/v1/guests/oauth/" + GuestOAuthProvider.PATH_VARIABLE + "/signup";

  private final GuestOidcClient oidc;
  private final GuestOAuthSignupFlow signups;
  private final AuthService auth;
  private final GuestOAuthCookies cookies;

  @PostMapping(path = SIGNUP_PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<ApiResponse<SignupResult>> signup(@PathVariable String provider,
      @Valid @RequestBody GuestSignUpRequest profile,
      HttpServletRequest request, HttpServletResponse response) {
    var selected = GuestOAuthProvider.fromPath(provider);
    var configured = oidc.configuration(selected);
    // 로그인 콜백 이후 다른 탭에서 게스트가 만들어졌을 수 있으므로 가입 직전에도 확인한다.
    if (auth.hasActiveSession(cookies.readGuest(request))) {
      var error = selected.linkRequired;
      return ResponseEntity.status(error.getHttpStatus())
          .body(new ApiResponse<>(error.getHttpStatus().value(), error.getMessage(),
              new SignupResult(SignupStatus.LINK_REQUIRED, null)));
    }

    // 해당 제공자에서 검증한 계정은 가입 증표에서 가져오고 본문에서는 프로필 선택값만 받는다.
    var registered = signups.complete(selected, cookies.read(request, configured, TemporaryCookie.SIGNUP), profile);
    cookies.clear(response, configured, TemporaryCookie.SIGNUP);
    cookies.issueGuest(response, configured, registered.session());
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(ApiResponse.create(new SignupResult(SignupStatus.SIGNED_UP, registered.guestId())));
  }

  public record SignupResult(SignupStatus status, Long guestId) {
  }

  public enum SignupStatus {
    SIGNED_UP,
    LINK_REQUIRED
  }
}
