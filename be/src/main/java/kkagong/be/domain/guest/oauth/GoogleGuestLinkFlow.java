package kkagong.be.domain.guest.oauth;

import jakarta.servlet.http.HttpServletRequest;
import kkagong.be.domain.guest.oauth.GoogleAuthorizationFlow.LinkBinding;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "kkagong.oauth.google", name = "enabled", havingValue = "true")
class GoogleGuestLinkFlow {

  private final GoogleAuthorizationFlow authorizations;
  private final GuestIdentityLinkService identities;

  String start(long guestId, long sessionId, HttpServletRequest request) {
    return authorizations.start(request, new LinkBinding(guestId, sessionId));
  }

  void complete(long guestId, long sessionId, String state, String code, String error) {
    // 외부 통신을 먼저 끝낸 뒤 저장 트랜잭션에서 세션을 재검증한다.
    var account = authorizations.complete(new LinkBinding(guestId, sessionId), state, code, error);
    identities.linkGoogle(guestId, sessionId, account.issuer(), account.subject());
  }

}
