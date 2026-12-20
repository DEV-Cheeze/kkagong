package kkagong.be.domain.guest.oauth;

import jakarta.servlet.http.HttpServletRequest;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.client.authentication.OAuth2LoginAuthenticationToken;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.oidc.authentication.OidcAuthorizationCodeAuthenticationProvider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.stereotype.Component;

@Component
class GuestOidcClient {

  private final Map<GuestOAuthProvider, GuestOidcRegistration> registrations = new EnumMap<>(GuestOAuthProvider.class);
  private final DefaultOAuth2AuthorizationRequestResolver authorizationRequests;
  private final OidcAuthorizationCodeAuthenticationProvider authenticationProvider;

  GuestOidcClient(List<GuestOidcRegistration> configuredProviders) {
    // 활성화한 제공자만 등록하고 OIDC 라이브러리는 두 제공자에서 공유한다.
    Map<String, ClientRegistration> requestRegistrations = new HashMap<>();
    for (var configured : configuredProviders) {
      registrations.put(configured.provider(), configured);
      requestRegistrations.put(configured.link().getRegistrationId(), configured.link());
      requestRegistrations.put(configured.login().getRegistrationId(), configured.login());
    }
    authorizationRequests = new DefaultOAuth2AuthorizationRequestResolver(
        requestRegistrations::get, "/oauth2/authorization");
    // Spring Security가 토큰 교환, ID 토큰의 서명·클레임·nonce 검증을 처리한다.
    // 식별 정보는 검증된 ID 토큰에서 읽으므로 UserInfo API 호출은 생략한다.
    authenticationProvider = new OidcAuthorizationCodeAuthenticationProvider(
        new RestClientAuthorizationCodeTokenResponseClient(), request -> {
          var idToken = request.getIdToken();
          return new DefaultOidcUser(List.of(new OidcUserAuthority(idToken)), idToken);
        });
  }

  GuestOidcRegistration configuration(GuestOAuthProvider provider) {
    var configured = registrations.get(provider);
    if (configured == null) {
      throw new ErrorException(ErrorCode.GUEST_OAUTH_PROVIDER_UNAVAILABLE);
    }
    return configured;
  }

  OAuth2AuthorizationRequest start(HttpServletRequest request, GuestOAuthProvider provider, Flow flow) {
    return authorizationRequests.resolve(request, registration(provider, flow).getRegistrationId());
  }

  VerifiedAccount verify(GuestOAuthProvider provider, Flow flow, OAuth2AuthorizationRequest request,
      String state, String code) {
    var response = OAuth2AuthorizationResponse.success(code)
        .redirectUri(request.getRedirectUri()).state(state).build();
    var exchange = new OAuth2AuthorizationExchange(request, response);
    var registration = registration(provider, flow);
    try {
      var authenticated = authenticationProvider.authenticate(new OAuth2LoginAuthenticationToken(registration, exchange));
      var user = (OidcUser) authenticated.getPrincipal();
      return new VerifiedAccount(provider, user.getIssuer().toString(), user.getSubject());
    } catch (AuthenticationException exception) {
      // 제공자 오류 본문이나 인가 코드가 외부 오류 응답에 포함되지 않도록 공통 오류로 변환한다.
      throw new ErrorException(flow.invalidRequest(provider));
    }
  }

  private ClientRegistration registration(GuestOAuthProvider provider, Flow flow) {
    var configured = configuration(provider);
    return flow == Flow.LINK ? configured.link() : configured.login();
  }

  record VerifiedAccount(GuestOAuthProvider provider, String issuer, String subject) {
  }

  enum Flow {
    LINK,
    LOGIN;

    ErrorCode invalidRequest(GuestOAuthProvider provider) {
      return this == LINK ? provider.invalidLink : provider.invalidLogin;
    }
  }
}
