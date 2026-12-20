package kkagong.be.domain.guest.oauth;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import kkagong.be.domain.guest.oauth.GuestOidcClient.Flow;
import kkagong.be.domain.guest.oauth.GuestOidcClient.VerifiedAccount;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class GuestAuthorizationFlow {

  static final Duration REQUEST_TTL = Duration.ofMinutes(5);

  private final GuestOidcClient oidc;
  private final Cache<String, PendingAuthorization> pending = Caffeine.newBuilder()
      .expireAfterWrite(REQUEST_TTL).maximumSize(4096).build();

  String start(HttpServletRequest request, Binding binding) {
    // state마다 제공자와 시작 주체를 보관한다. 연동은 게스트 세션, 로그인은 브라우저 쿠키에 묶인다.
    var authorization = oidc.start(request, binding.provider(), binding.flow());
    pending.put(authorization.getState(), new PendingAuthorization(binding, authorization));
    return authorization.getAuthorizationRequestUri();
  }

  VerifiedAccount complete(Binding binding, String state, String code, String error) {
    oidc.configuration(binding.provider());
    var started = pending.getIfPresent(state);
    if (started == null || started.binding().provider() != binding.provider()
        || started.binding().flow() != binding.flow()) {
      throw new ErrorException(binding.flow().invalidRequest(binding.provider()));
    }
    if (!started.binding().equals(binding)) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }

    // 제공자·흐름·시작 주체가 일치할 때만 state를 한 번 소비한 뒤 토큰을 교환한다.
    if (!pending.asMap().remove(state, started) || error != null || code == null || code.isBlank()) {
      throw new ErrorException(binding.flow().invalidRequest(binding.provider()));
    }
    return oidc.verify(binding.provider(), binding.flow(), started.authorization(), state, code);
  }

  sealed interface Binding permits LinkBinding, LoginBinding {
    GuestOAuthProvider provider();
    Flow flow();
  }

  record LinkBinding(GuestOAuthProvider provider, long guestId, long sessionId) implements Binding {
    @Override public Flow flow() { return Flow.LINK; }
  }

  record LoginBinding(GuestOAuthProvider provider, String browserToken) implements Binding {
    @Override public Flow flow() { return Flow.LOGIN; }
  }

  private record PendingAuthorization(Binding binding, OAuth2AuthorizationRequest authorization) {
  }
}
