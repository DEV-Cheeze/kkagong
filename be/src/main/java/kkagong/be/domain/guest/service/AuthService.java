package kkagong.be.domain.guest.service;

import jakarta.transaction.Transactional;
import java.time.Clock;
import java.time.Instant;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.guest.repository.GuestSessionRepository;
import kkagong.be.domain.guest.repository.GuestSessionRepository.AuthenticationRow;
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
    return authenticateSession(token).getGuestId();
  }

  @Transactional
  public AuthenticatedStompSession validateStompSession(String token) {
    // STOMP는 연결이 열린 뒤에도 같은 로그인 세션을 확인할 수 있게 행 ID를 함께 전달한다.
    AuthenticationRow session = authenticateSession(token);
    return new AuthenticatedStompSession(session.getGuestId(), session.getSessionId());
  }

  private AuthenticationRow authenticateSession(String token) {
    // 받은 쿠키를 해싱해 해당 세션과 소유 게스트를 조회한다.
    String tokenHash = sessionTokenGenerator.hashForLookup(token);
    var session = guestSessionRepository.findAuthentication(tokenHash)
        .orElseThrow(() -> new ErrorException(ErrorCode.UNAUTHORIZED));

    // 발급과 갱신에 사용하는 실제 시각을 기준으로 세션이 아직 유효한지 확인한다.
    if (session.getRevokedAt() != null || !session.getExpiresAt().isAfter(Instant.now())) {
      throw new ErrorException(ErrorCode.EXPIRED_TOKEN);
    }
    // 세션이나 게스트 조회 후 삭제가 커밋됐을 수 있으므로 방문을 기록할 때 게스트를 다시 확인한다.
    if (!visitStore.startVisitIfGuestExists(session.getGuestId(), clock.instant(), guestRepository::existsById)) {
      throw new ErrorException(ErrorCode.UNAUTHORIZED);
    }
    return session;
  }

  public record AuthenticatedStompSession(long guestId, long sessionId) {
  }
}
