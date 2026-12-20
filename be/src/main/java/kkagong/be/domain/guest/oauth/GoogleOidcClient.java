package kkagong.be.domain.guest.oauth;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.client.authentication.OAuth2LoginAuthenticationToken;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.oidc.authentication.OidcAuthorizationCodeAuthenticationProvider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "kkagong.oauth.google", name = "enabled", havingValue = "true")
class GoogleOidcClient {

  private final InMemoryClientRegistrationRepository registrations;
  private final DefaultOAuth2AuthorizationRequestResolver authorizationRequests;
  private final OidcAuthorizationCodeAuthenticationProvider authenticationProvider;

  GoogleOidcClient(@Qualifier("googleGuestClientRegistration") ClientRegistration linkRegistration,
      @Value("${kkagong.oauth.google.login-redirect-uri:}") String loginRedirectUri) {
    // 로그인과 연동은 같은 제공자를 사용하되 각 콜백 주소와 인가 요청을 구분한다.
    String redirectUri = loginRedirectUri.isBlank()
        ? URI.create(linkRegistration.getRedirectUri()).resolve(GoogleGuestLoginController.CALLBACK_PATH).toString()
        : loginRedirectUri;
    var loginRegistration = ClientRegistration.withClientRegistration(linkRegistration)
        .registrationId(Flow.LOGIN.registrationId).redirectUri(redirectUri).build();
    registrations = new InMemoryClientRegistrationRepository(linkRegistration, loginRegistration);
    authorizationRequests = new DefaultOAuth2AuthorizationRequestResolver(registrations, "/oauth2/authorization");
    // Spring Security가 토큰 교환, ID 토큰의 서명·클레임·nonce 검증을 처리한다.
    // 식별 정보는 검증된 ID 토큰에서 읽으므로 UserInfo API 호출은 생략한다.
    authenticationProvider = new OidcAuthorizationCodeAuthenticationProvider(
        new RestClientAuthorizationCodeTokenResponseClient(), request -> {
          var idToken = request.getIdToken();
          return new DefaultOidcUser(List.of(new OidcUserAuthority(idToken)), idToken);
        });
  }

  OAuth2AuthorizationRequest start(HttpServletRequest request, Flow flow) {
    return authorizationRequests.resolve(request, flow.registrationId);
  }

  boolean usesSecureLoginCookie() {
    return "https".equalsIgnoreCase(URI.create(registrations.findByRegistrationId(Flow.LOGIN.registrationId)
        .getRedirectUri()).getScheme());
  }

  VerifiedAccount verify(Flow flow, OAuth2AuthorizationRequest request, String state, String code) {
    var response = OAuth2AuthorizationResponse.success(code)
        .redirectUri(request.getRedirectUri()).state(state).build();
    var exchange = new OAuth2AuthorizationExchange(request, response);
    var registration = registrations.findByRegistrationId(flow.registrationId);
    try {
      var authenticated = authenticationProvider.authenticate(new OAuth2LoginAuthenticationToken(registration, exchange));
      var user = (OidcUser) authenticated.getPrincipal();
      return new VerifiedAccount(user.getIssuer().toString(), user.getSubject());
    } catch (AuthenticationException exception) {
      // 제공자 오류 본문이나 인가 코드가 외부 오류 응답에 포함되지 않도록 공통 오류로 변환한다.
      throw new ErrorException(flow.invalidRequest);
    }
  }

  record VerifiedAccount(String issuer, String subject) {
  }

  enum Flow {
    LINK(GoogleOidcConfiguration.GOOGLE, ErrorCode.INVALID_GOOGLE_LINK_REQUEST),
    LOGIN("google-login", ErrorCode.INVALID_GOOGLE_LOGIN_REQUEST);

    private final String registrationId;
    final ErrorCode invalidRequest;

    Flow(String registrationId, ErrorCode invalidRequest) {
      this.registrationId = registrationId;
      this.invalidRequest = invalidRequest;
    }
  }
}
