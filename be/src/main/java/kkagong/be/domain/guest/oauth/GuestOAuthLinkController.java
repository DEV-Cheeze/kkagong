package kkagong.be.domain.guest.oauth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import kkagong.be.global.response.ApiResponse;
import kkagong.be.global.security.GuestAuthenticationFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class GuestOAuthLinkController {

  public static final String START_PATH = "/api/v1/guests/me/oauth/" + GuestOAuthProvider.PATH_VARIABLE + "/link";
  public static final String CALLBACK_PATH = START_PATH + "/callback";

  private final GuestOAuthLinkFlow flow;
  private final GuestOidcClient oidc;
  private final GuestOAuthCookies cookies;

  @PostMapping(path = START_PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
  public ApiResponse<AuthorizationUrl> start(@PathVariable String provider, @AuthenticationPrincipal Long guestId,
      @RequestAttribute(GuestAuthenticationFilter.GUEST_SESSION_ID_ATTRIBUTE) Long sessionId,
      HttpServletRequest request) {
    // JSON POST로 시작해 일반 폼 전송을 제한하고, 프론트에는 선택한 제공자의 동의 화면 주소를 반환한다.
    return ApiResponse.ok(new AuthorizationUrl(flow.start(GuestOAuthProvider.fromPath(provider), guestId, sessionId,
        request)));
  }

  @GetMapping(CALLBACK_PATH)
  public ApiResponse<LinkResult> complete(@PathVariable String provider, @AuthenticationPrincipal Long guestId,
      @RequestAttribute(GuestAuthenticationFilter.GUEST_SESSION_ID_ATTRIBUTE) Long sessionId,
      @RequestParam String state, @RequestParam(required = false) String code,
      @RequestParam(required = false) String error, HttpServletResponse response) {
    GuestOAuthProvider selected = GuestOAuthProvider.fromPath(provider);
    var login = flow.complete(selected, guestId, sessionId, state, code, error);
    if (login.isPresent()) {
      // 기존 계정으로 전환할 때만 커밋된 새 세션의 쿠키를 내려준다.
      cookies.issueGuest(response, oidc.configuration(selected), login.get().session());
      return ApiResponse.ok(new LinkResult(LinkStatus.LOGGED_IN));
    }
    return ApiResponse.ok(new LinkResult(LinkStatus.LINKED));
  }

  public record AuthorizationUrl(String authorizationUrl) {
  }

  public record LinkResult(LinkStatus status) {
  }

  public enum LinkStatus {
    LINKED,
    LOGGED_IN
  }
}
