package kkagong.be.domain.guest.oauth;

import jakarta.servlet.http.HttpServletRequest;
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

  @PostMapping(path = START_PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
  public ApiResponse<AuthorizationUrl> start(@PathVariable String provider, @AuthenticationPrincipal Long guestId,
      @RequestAttribute(GuestAuthenticationFilter.GUEST_SESSION_ID_ATTRIBUTE) Long sessionId,
      HttpServletRequest request) {
    // JSON POST로 시작해 일반 폼 전송을 제한하고, 프론트에는 선택한 제공자의 동의 화면 주소를 반환한다.
    return ApiResponse.ok(new AuthorizationUrl(flow.start(GuestOAuthProvider.fromPath(provider), guestId, sessionId,
        request)));
  }

  @GetMapping(CALLBACK_PATH)
  public ApiResponse<Void> complete(@PathVariable String provider, @AuthenticationPrincipal Long guestId,
      @RequestAttribute(GuestAuthenticationFilter.GUEST_SESSION_ID_ATTRIBUTE) Long sessionId,
      @RequestParam String state, @RequestParam(required = false) String code,
      @RequestParam(required = false) String error) {
    // 콜백도 쿠키로 인증한 세션을 사용한다. 소셜 토큰을 응답이나 서비스 쿠키에 담지 않는다.
    flow.complete(GuestOAuthProvider.fromPath(provider), guestId, sessionId, state, code, error);
    return ApiResponse.ok_noContent();
  }

  public record AuthorizationUrl(String authorizationUrl) {
  }
}
