package kkagong.be.domain.guest.repository;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import kkagong.be.domain.guest.entity.GuestSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GuestSessionRepository extends JpaRepository<GuestSession, Long> {

  // 쿠키 해시로 인증 판단과 게스트 식별에 필요한 값만 조회한다.
  @Query("""
      SELECT s.id AS sessionId, s.guest.guestId AS guestId,
             s.expiresAt AS expiresAt, s.revokedAt AS revokedAt
      FROM GuestSession s WHERE s.tokenHash = :tokenHash
      """)
  Optional<AuthenticationRow> findAuthentication(@Param("tokenHash") String tokenHash);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT s FROM GuestSession s WHERE s.id = :sessionId AND s.guest.guestId = :guestId")
  Optional<GuestSession> findForUpdate(@Param("guestId") long guestId, @Param("sessionId") long sessionId);

  // 연결 중인 로그인 세션의 만료 시각만 조회한다. 삭제·폐기된 세션은 결과에 없다.
  @Query("""
      SELECT s.id AS sessionId, s.expiresAt AS expiresAt
      FROM GuestSession s WHERE s.id IN :sessionIds AND s.revokedAt IS NULL
      """)
  List<SocketExpiration> findSocketExpirations(@Param("sessionIds") Collection<Long> sessionIds);

  // 재방문에서 요청 세션이 여전히 유효할 때만 만료 시각을 갱신한다.
  @Modifying
  @Query("""
      UPDATE GuestSession s SET s.expiresAt = :expiresAt
      WHERE s.guest.guestId = :guestId AND s.tokenHash = :tokenHash
        AND s.expiresAt > :now AND s.revokedAt IS NULL
      """)
  int renewActiveExpiration(@Param("guestId") Long guestId, @Param("tokenHash") String tokenHash,
      @Param("now") Instant now, @Param("expiresAt") Instant expiresAt);

  interface AuthenticationRow {
    Long getSessionId();
    Long getGuestId();

    Instant getExpiresAt();

    Instant getRevokedAt();
  }

  interface SocketExpiration {
    Long getSessionId();
    Instant getExpiresAt();
  }
}
