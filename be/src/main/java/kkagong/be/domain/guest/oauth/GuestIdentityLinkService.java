package kkagong.be.domain.guest.oauth;

import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.Optional;
import kkagong.be.domain.guest.oauth.GuestOidcClient.VerifiedAccount;
import kkagong.be.domain.guest.repository.GuestIdentityRepository;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.guest.repository.GuestSessionRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class GuestIdentityLinkService {

  private final GuestRepository guests;
  private final GuestSessionRepository sessions;
  private final GuestIdentityRepository identities;

  @Transactional
  public Optional<Long> linkOrFindExistingGuest(long guestId, long sessionId, VerifiedAccount account) {
    // 게스트 삭제와 재방문에서 사용하는 순서대로 게스트 행을 먼저 잠근다.
    if (guests.lockGuestForUpdate(guestId).isEmpty()) {
      throw new ErrorException(ErrorCode.UNAUTHORIZED);
    }
    // 제공자 응답을 기다리는 사이 폐기·만료된 세션이 연결을 저장하지 못하도록 잠금 뒤 재검증한다.
    var session = sessions.findForUpdate(guestId, sessionId)
        .orElseThrow(() -> new ErrorException(ErrorCode.UNAUTHORIZED));
    if (!session.isActiveAt(Instant.now())) {
      throw new ErrorException(ErrorCode.EXPIRED_TOKEN);
    }

    // 미연동이면 현재 게스트에 저장한다. 충돌이 나면 검증된 계정의 실제 소유자를 확인한다.
    String provider = account.provider().name();
    if (identities.insertIfAbsent(guestId, provider, account.issuer(), account.subject())) {
      return Optional.empty();
    }
    long ownerId = identities.findGuestId(provider, account.issuer(), account.subject())
        .orElseThrow(() -> new ErrorException(account.provider().linkConflict));
    return ownerId == guestId ? Optional.empty() : Optional.of(ownerId);
  }
}
