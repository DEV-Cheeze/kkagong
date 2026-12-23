package kkagong.be.domain.guest.oauth;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;
import kkagong.be.domain.guest.oauth.GuestAuthorizationFlow.LinkBinding;
import kkagong.be.domain.guest.oauth.GuestOAuthLoginService.Login;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class GuestOAuthLinkFlow {

  private final GuestAuthorizationFlow authorizations;
  private final GuestIdentityLinkService identities;
  private final GuestOAuthLoginService logins;

  String start(GuestOAuthProvider provider, long guestId, long sessionId, HttpServletRequest request) {
    return authorizations.start(request, new LinkBinding(provider, guestId, sessionId));
  }

  Optional<Login> complete(GuestOAuthProvider provider, long guestId, long sessionId, String state, String code,
      String error) {
    // 외부 통신을 먼저 끝낸 뒤 저장 트랜잭션에서 세션을 재검증한다.
    var account = authorizations.complete(new LinkBinding(provider, guestId, sessionId), state, code, error);
    // 현재 게스트의 행 잠금을 해제한 후 기존 계정에 새 세션을 발급한다.
    return identities.linkOrFindExistingGuest(guestId, sessionId, account).map(logins::loginLinkedGuest);
  }
}
