package kkagong.be.domain.guest.oauth;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcScopes;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "kkagong.oauth.kakao", name = "enabled", havingValue = "true")
class KakaoOidcConfiguration {

  private static final String ISSUER = "https://kauth.kakao.com";

  @Bean
  ClientRegistration kakaoGuestClientRegistration(
      @Value("${kkagong.oauth.kakao.client-id}") String restApiKey,
      @Value("${kkagong.oauth.kakao.client-secret}") String clientSecret,
      @Value("${kkagong.oauth.kakao.redirect-uri}") String redirectUri) {
    // 카카오 REST API 키로 인가를 시작하고 토큰 교환 시에는 client_secret을 폼 본문에 보낸다.
    return ClientRegistration.withRegistrationId(GuestOAuthProvider.KAKAO.path())
        .clientId(restApiKey)
        .clientSecret(clientSecret)
        .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
        .issuerUri(ISSUER)
        .authorizationUri(ISSUER + "/oauth/authorize")
        .tokenUri(ISSUER + "/oauth/token")
        .jwkSetUri(ISSUER + "/.well-known/jwks.json")
        .redirectUri(redirectUri)
        .scope(OidcScopes.OPENID)
        .clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(true).build())
        .clientName("Kakao")
        .build();
  }

  @Bean
  GuestOidcRegistration kakaoGuestOidcRegistration(
      @Qualifier("kakaoGuestClientRegistration") ClientRegistration registration,
      @Value("${kkagong.oauth.kakao.login-redirect-uri:}") String loginRedirect,
      @Value("${kkagong.oauth.kakao.login-result-uri:}") String resultUri) {
    return GuestOidcRegistration.create(GuestOAuthProvider.KAKAO, registration, loginRedirect, resultUri);
  }
}
