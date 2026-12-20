package kkagong.be.domain.guest.oauth;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import org.springframework.beans.factory.annotation.Qualifier;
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

  private final ClientRegistration registration;
  private final DefaultOAuth2AuthorizationRequestResolver authorizationRequests;
  private final OidcAuthorizationCodeAuthenticationProvider authenticationProvider;

  GoogleOidcClient(@Qualifier("googleGuestClientRegistration") ClientRegistration registration) {
    this.registration = registration;
    authorizationRequests = new DefaultOAuth2AuthorizationRequestResolver(
        new InMemoryClientRegistrationRepository(registration), "/oauth2/authorization");
    // Spring Security가 토큰 교환, ID 토큰의 서명·클레임·nonce 검증을 처리한다.
    // 식별 정보는 검증된 ID 토큰에서 읽으므로 UserInfo API 호출은 생략한다.
    authenticationProvider = new OidcAuthorizationCodeAuthenticationProvider(
        new RestClientAuthorizationCodeTokenResponseClient(), request -> {
          var idToken = request.getIdToken();
          return new DefaultOidcUser(List.of(new OidcUserAuthority(idToken)), idToken);
        });
  }

  OAuth2AuthorizationRequest start(HttpServletRequest request) {
    return authorizationRequests.resolve(request, GoogleOidcConfiguration.GOOGLE);
  }

  VerifiedAccount verify(OAuth2AuthorizationRequest request, String state, String code) {
    var response = OAuth2AuthorizationResponse.success(code)
        .redirectUri(request.getRedirectUri()).state(state).build();
    var exchange = new OAuth2AuthorizationExchange(request, response);
    try {
      var authenticated = authenticationProvider.authenticate(new OAuth2LoginAuthenticationToken(registration, exchange));
      var user = (OidcUser) authenticated.getPrincipal();
      return new VerifiedAccount(user.getIssuer().toString(), user.getSubject());
    } catch (AuthenticationException exception) {
      // 제공자 오류 본문이나 인가 코드가 외부 오류 응답에 포함되지 않도록 공통 오류로 변환한다.
      throw new ErrorException(ErrorCode.INVALID_GOOGLE_LINK_REQUEST);
    }
  }

  record VerifiedAccount(String issuer, String subject) {
  }
}
