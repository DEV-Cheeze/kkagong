package kkagong.be.domain.guest.repository;

import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import kkagong.be.domain.guest.entity.Guest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GuestRepository extends JpaRepository<Guest, Long> {


  Optional<Guest> findByAuthTokenHash(String authTokenHash);

  @Query("SELECT g.expiresAt FROM Guest g WHERE g.guestId = :guestId")
  Optional<LocalDateTime> findExpiresAtByGuestId(@Param("guestId") Long guestId);

  // 직전 접속일 조회와 접속 갱신을 같은 게스트 행에서 직렬화한다.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT g.lastSeenAt FROM Guest g WHERE g.guestId = :guestId")
  Optional<LocalDateTime> findLastSeenAtForUpdate(@Param("guestId") Long guestId);

  // 관리자 연장 기한을 보존하고, 이어지는 엔티티 조회가 DB 반영값을 읽도록 컨텍스트를 비운다.
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query("""
      UPDATE Guest
      SET expiresAt = GREATEST(expiresAt, :newExpiresAt), lastSeenAt = :now
      WHERE guestId = :id AND expiresAt > :now
      """)
  int renewGuestExpiration(@Param("id") Long guestId, @Param("now") LocalDateTime now,
      @Param("newExpiresAt") LocalDateTime newExpiresAt);

  // 만료 스캔에서 게스트 엔티티 대신 삭제 후보 ID만 읽는다.
  @Query("""
      SELECT g.guestId FROM Guest g
      WHERE g.expiresAt <= :cutoff AND g.guestId > :lastGuestId
      ORDER BY g.guestId
      """)
  List<Long> findExpiredGuestIds(@Param("cutoff") LocalDateTime cutoff,
      @Param("lastGuestId") long lastGuestId, Pageable batch);

  @Query(value = """
      SELECT guest_id
      FROM guest
      WHERE guest_id = :guestId
      FOR UPDATE
      """, nativeQuery = true)
  Optional<Long> lockGuestForUpdate(@Param("guestId") Long guestId);

  @Modifying
  @Query("""
      DELETE FROM Guest
      WHERE guestId = :guestId
      """)
  int deleteGuestRow(@Param("guestId") Long guestId);

  @Modifying
  @Query("""
      DELETE FROM Guest
      WHERE guestId = :guestId AND expiresAt <= :now
      """)
  int deleteExpiredGuestRow(@Param("guestId") Long guestId, @Param("now") LocalDateTime now);

  @Query(value = """
    SELECT guest_id
    FROM guest
    WHERE guest_id IN (:guestIds)
    ORDER BY guest_id
    FOR KEY SHARE
    """, nativeQuery = true)
  Set<Long> lockExistingGuestIds(@Param("guestIds") List<Long> guestIds); //게스트 락

}
