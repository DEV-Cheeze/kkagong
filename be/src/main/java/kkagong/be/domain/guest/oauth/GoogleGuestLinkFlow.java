package kkagong.be.domain.guest.oauth;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "kkagong.oauth.google", name = "enabled", havingValue = "true")
class GoogleGuestLinkFlow {

  private final GoogleOidcClient google;
  private final GuestIdentityLinkService identities;
  private final Cache<String, PendingLink> pendingLinks = Caffeine.newBuilder()
      .expireAfterWrite(Duration.ofMinutes(5)).maximumSize(4096).build();

  String start(long guestId, long sessionId, HttpServletRequest request) {
    // 인가 요청의 state에 시작한 게스트와 로그인 세션을 묶고, 검증에 필요한 값만 잠시 보관한다.
    var authorization = google.start(request);
    pendingLinks.put(authorization.getState(), new PendingLink(guestId, sessionId, authorization));
    return authorization.getAuthorizationRequestUri();
  }

  void complete(long guestId, long sessionId, String state, String code, String error) {
    PendingLink pending = pendingLinks.getIfPresent(state);
    if (pending == null) {
      throw new ErrorException(ErrorCode.INVALID_GOOGLE_LINK_REQUEST);
    }
    if (pending.guestId() != guestId || pending.sessionId() != sessionId) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }

    // 같은 세션에서만 state를 한 번 소비한다. 동시 콜백도 한 건만 구글 토큰 교환으로 진행한다.
    if (!pendingLinks.asMap().remove(state, pending) || error != null || code == null || code.isBlank()) {
      throw new ErrorException(ErrorCode.INVALID_GOOGLE_LINK_REQUEST);
    }
    // 외부 통신을 먼저 끝낸 뒤 저장 트랜잭션에서 세션을 재검증한다.
    var account = google.verify(pending.authorization(), state, code);
    identities.linkGoogle(guestId, sessionId, account.issuer(), account.subject());
  }

  private record PendingLink(long guestId, long sessionId, OAuth2AuthorizationRequest authorization) {
  }
}
