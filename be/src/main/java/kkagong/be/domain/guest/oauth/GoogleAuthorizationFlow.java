package kkagong.be.domain.guest.oauth;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import kkagong.be.domain.guest.oauth.GoogleOidcClient.Flow;
import kkagong.be.domain.guest.oauth.GoogleOidcClient.VerifiedAccount;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "kkagong.oauth.google", name = "enabled", havingValue = "true")
class GoogleAuthorizationFlow {

  static final Duration REQUEST_TTL = Duration.ofMinutes(5);

  private final GoogleOidcClient google;
  private final Cache<String, PendingAuthorization> pending = Caffeine.newBuilder()
      .expireAfterWrite(REQUEST_TTL).maximumSize(4096).build();

  String start(HttpServletRequest request, Binding binding) {
    // state마다 인가 요청과 시작 주체를 보관한다. 연동은 게스트 세션, 로그인은 브라우저 쿠키에 묶인다.
    var authorization = google.start(request, binding.flow());
    pending.put(authorization.getState(), new PendingAuthorization(binding, authorization));
    return authorization.getAuthorizationRequestUri();
  }

  VerifiedAccount complete(Binding binding, String state, String code, String error) {
    var started = pending.getIfPresent(state);
    if (started == null || started.binding().flow() != binding.flow()) {
      throw new ErrorException(binding.flow().invalidRequest);
    }
    if (!started.binding().equals(binding)) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }

    // 흐름과 시작 주체가 일치할 때만 state를 소비한다. 동시 콜백의 구글 토큰 교환은 한 건만 허용한다.
    if (!pending.asMap().remove(state, started) || error != null || code == null || code.isBlank()) {
      throw new ErrorException(binding.flow().invalidRequest);
    }
    return google.verify(binding.flow(), started.authorization(), state, code);
  }

  sealed interface Binding permits LinkBinding, LoginBinding {
    Flow flow();
  }

  record LinkBinding(long guestId, long sessionId) implements Binding {
    @Override public Flow flow() { return Flow.LINK; }
  }

  record LoginBinding(String browserToken) implements Binding {
    @Override public Flow flow() { return Flow.LOGIN; }
  }

  private record PendingAuthorization(Binding binding, OAuth2AuthorizationRequest authorization) {
  }
}
