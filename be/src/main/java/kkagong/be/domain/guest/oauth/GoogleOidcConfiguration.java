package kkagong.be.domain.guest.oauth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.oidc.OidcScopes;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "kkagong.oauth.google", name = "enabled", havingValue = "true")
class GoogleOidcConfiguration {

  static final String GOOGLE = "google";

  @Bean
  ClientRegistration googleGuestClientRegistration(
      @Value("${kkagong.oauth.google.client-id}") String clientId,
      @Value("${kkagong.oauth.google.client-secret}") String clientSecret,
      @Value("${kkagong.oauth.google.redirect-uri}") String redirectUri) {
    // 서버 설정의 콜백 주소와 구글 발급자를 사용하고, 계정 식별에 필요한 openid 권한만 요청한다.
    return CommonOAuth2Provider.GOOGLE.getBuilder(GOOGLE)
        .clientId(clientId)
        .clientSecret(clientSecret)
        .issuerUri("https://accounts.google.com")
        .redirectUri(redirectUri)
        .scope(OidcScopes.OPENID)
        .clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(true).build())
        .build();
  }
}
