package kkagong.be.domain.guest.oauth;

import java.util.Optional;
import kkagong.be.domain.guest.oauth.GoogleOidcClient.VerifiedAccount;
import kkagong.be.domain.guest.repository.GuestIdentityRepository;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.domain.guest.service.GuestService.IssuedSession;
import kkagong.be.domain.sanction.service.GuestRestrictionService;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "kkagong.oauth.google", name = "enabled", havingValue = "true")
class GoogleGuestLoginService {

  private final GuestIdentityRepository identities;
  private final GuestService guests;
  private final GuestRestrictionService restrictions;

  Optional<Login> login(VerifiedAccount account) {
    // 연결을 찾지 못하면 게스트나 세션을 만들지 않고 가입 단계로 넘긴다.
    return identities.findGuestId("GOOGLE", account.issuer(), account.subject()).map(guestId -> {
      // 콜백에는 게스트 쿠키가 없어도 도달한다. 찾아낸 게스트의 전체 이용 제한을 확인한다.
      if (restrictions.isFullServiceRestricted(guestId)) {
        throw new ErrorException(ErrorCode.FULL_SERVICE_RESTRICTED);
      }
      return new Login(guestId, guests.issueSessionForLogin(guestId));
    });
  }

  record Login(long guestId, IssuedSession session) {
  }
}
