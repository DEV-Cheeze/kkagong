package kkagong.be.domain.guest.service;

import jakarta.transaction.Transactional;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.guest.repository.GuestSessionRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthService {

  private final GuestRepository guestRepository;
  private final GuestSessionRepository guestSessionRepository;
  private final SessionTokenGenerator sessionTokenGenerator;
  private final InMemoryVisitStore visitStore;
  private final Clock clock;

  @Transactional
  public Long validateHttpSession(String token) {
    // 받은 쿠키를 해싱해 해당 세션과 소유 게스트를 조회한다.
    String tokenHash = sessionTokenGenerator.hashForLookup(token);
    var session = guestSessionRepository.findAuthentication(tokenHash)
        .orElseThrow(() -> new ErrorException(ErrorCode.UNAUTHORIZED));

    // 발급과 갱신에 사용하는 실제 시각을 기준으로 세션이 아직 유효한지 확인한다.
    if (session.getRevokedAt() != null || !session.getExpiresAt().isAfter(Instant.now())) {
      throw new ErrorException(ErrorCode.EXPIRED_TOKEN);
    }
    return startVisit(session.getGuestId());
  }

  @Transactional
  public Long validateToken(String token) {

    String tokenHash = sessionTokenGenerator.hashForLookup(token);

    Guest guest = guestRepository.findByAuthTokenHash(tokenHash).orElseThrow(() -> new ErrorException(
        ErrorCode.UNAUTHORIZED)); //필터 관련 에러이기에 사용자가 존재하지 않는다는 에러를 반환할 경우, 공격자가 추론하기 쉬워 변경

    LocalDateTime now = LocalDateTime.now();

    if(!guest.getExpiresAt().isAfter(now)){ //토큰 만료 검사
      throw new ErrorException(ErrorCode.EXPIRED_TOKEN);
    }

    return startVisit(guest.getGuestId());
  }

  private Long startVisit(Long guestId) {
    // 세션이나 게스트 조회 후 삭제가 커밋됐을 수 있으므로 방문을 기록할 때 게스트를 다시 확인한다.
    if (!visitStore.startVisitIfGuestExists(guestId, clock.instant(), guestRepository::existsById)) {
      throw new ErrorException(ErrorCode.UNAUTHORIZED);
    }
    return guestId;
  }
}
