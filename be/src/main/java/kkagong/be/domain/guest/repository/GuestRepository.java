package kkagong.be.domain.guest.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import kkagong.be.domain.guest.entity.Guest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GuestRepository extends JpaRepository<Guest, Long> {


  Optional<Guest> findByAuthTokenHash(String authTokenHash);

  @Modifying
  @Query("""
      UPDATE Guest
      SET expiresAt = :newExpiresAt, lastSeenAt = :now
      WHERE guestId = :id AND expiresAt > :now
      """)
  int renewGuestExpiration(@Param("id") Long guestId, @Param("now") LocalDateTime now,
      @Param("newExpiresAt") LocalDateTime newExpiresAt);

  @Query(value = """
      SELECT guest_id
      FROM guest
      WHERE guest_id = :guestId
      FOR UPDATE
      """, nativeQuery = true)
  Optional<Long> lockGuestForDeletion(@Param("guestId") Long guestId);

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
