package kkagong.be.domain.guest.oauth;

import jakarta.transaction.Transactional;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.oauth.GoogleOidcClient.VerifiedAccount;
import kkagong.be.domain.guest.repository.GuestIdentityRepository;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.domain.guest.service.GuestService.RegisteredGuest;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "kkagong.oauth.google", name = "enabled", havingValue = "true")
class GoogleGuestSignupService {

  private final GuestService guests;
  private final GuestRepository guestRepository;
  private final GuestIdentityRepository identities;

  @Transactional
  public RegisteredGuest signup(GuestSignUpRequest request, VerifiedAccount account) {
    // 일반 가입과 같은 기본값으로 게스트·설정·첫 세션을 생성한다.
    RegisteredGuest registered = guests.registerGuest(request);
    // JDBC로 연결을 저장하기 전에 JPA의 변경을 같은 트랜잭션에서 DB에 반영한다.
    guestRepository.flush();

    // 두 브라우저가 같은 구글 계정으로 가입해도 UNIQUE를 통과한 한 건만 커밋한다.
    if (!identities.insertIfAbsent(registered.guestId(), "GOOGLE", account.issuer(), account.subject())) {
      throw new ErrorException(ErrorCode.GOOGLE_ACCOUNT_LINK_CONFLICT);
    }
    return registered;
  }
}
