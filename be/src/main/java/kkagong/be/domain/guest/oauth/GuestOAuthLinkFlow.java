package kkagong.be.domain.guest.oauth;

import jakarta.servlet.http.HttpServletRequest;
import kkagong.be.domain.guest.oauth.GuestAuthorizationFlow.LinkBinding;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class GuestOAuthLinkFlow {

  private final GuestAuthorizationFlow authorizations;
  private final GuestIdentityLinkService identities;

  String start(GuestOAuthProvider provider, long guestId, long sessionId, HttpServletRequest request) {
    return authorizations.start(request, new LinkBinding(provider, guestId, sessionId));
  }

  void complete(GuestOAuthProvider provider, long guestId, long sessionId, String state, String code, String error) {
    // 외부 통신을 먼저 끝낸 뒤 저장 트랜잭션에서 세션을 재검증한다.
    var account = authorizations.complete(new LinkBinding(provider, guestId, sessionId), state, code, error);
    identities.link(guestId, sessionId, account);
  }
}
