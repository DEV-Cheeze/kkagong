package kkagong.be.domain.guest.oauth;

import java.util.Optional;
import kkagong.be.domain.guest.oauth.GuestOidcClient.VerifiedAccount;
import kkagong.be.domain.guest.repository.GuestIdentityRepository;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.domain.guest.service.GuestService.IssuedSession;
import kkagong.be.domain.sanction.service.GuestRestrictionService;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class GuestOAuthLoginService {

  private final GuestIdentityRepository identities;
  private final GuestService guests;
  private final GuestRestrictionService restrictions;

  Optional<Login> login(VerifiedAccount account) {
    // 연결을 찾지 못하면 게스트나 세션을 만들지 않고 가입 단계로 넘긴다.
    return identities.findGuestId(account.provider().name(), account.issuer(), account.subject())
        .map(this::loginLinkedGuest);
  }

  Login loginLinkedGuest(long guestId) {
    // 검증된 소셜 계정의 소유자에게 기존 로그인 정책으로 새 기기 세션을 발급한다.
    if (restrictions.isFullServiceRestricted(guestId)) {
      throw new ErrorException(ErrorCode.FULL_SERVICE_RESTRICTED);
    }
    return new Login(guestId, guests.issueSessionForLogin(guestId));
  }

  record Login(long guestId, IssuedSession session) {
  }
}
