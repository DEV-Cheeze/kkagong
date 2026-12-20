package kkagong.be.domain.guest.oauth;

import java.net.URI;
import org.springframework.security.oauth2.client.registration.ClientRegistration;

record GuestOidcRegistration(GuestOAuthProvider provider, ClientRegistration link, ClientRegistration login,
                             String resultUri) {

  static GuestOidcRegistration create(GuestOAuthProvider provider, ClientRegistration link,
      String loginRedirectUri, String resultUri) {
    // 연동과 로그인은 같은 앱 자격증명을 사용하되 각각 등록한 콜백 주소를 사용한다.
    String redirectUri = loginRedirectUri.isBlank()
        ? URI.create(link.getRedirectUri()).resolve(GuestOAuthLoginController.CALLBACK_PATH
            .replace(GuestOAuthProvider.PATH_VARIABLE, provider.path())).toString()
        : loginRedirectUri;
    var login = ClientRegistration.withClientRegistration(link)
        .registrationId(provider.path() + "-login").redirectUri(redirectUri).build();
    return new GuestOidcRegistration(provider, link, login, resultUri);
  }

  boolean usesSecureCookie() {
    return "https".equalsIgnoreCase(URI.create(login.getRedirectUri()).getScheme());
  }
}
