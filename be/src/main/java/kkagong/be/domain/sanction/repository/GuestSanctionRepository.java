package kkagong.be.domain.sanction.repository;

import java.time.OffsetDateTime;
import kkagong.be.domain.sanction.entity.GuestSanction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GuestSanctionRepository extends JpaRepository<GuestSanction, Long> {

  // 기간제와 무기한 제한 중 현재 효력이 있는 행이 하나라도 있으면 공동 카페 접근을 막는다.
  @Query(value = """
      SELECT EXISTS (
        SELECT 1
        FROM guest_sanction
        WHERE guest_id = :guestId
          AND type = 'SHARED_ROOM_RESTRICTION'
          AND applied_at <= :now
          AND released_at IS NULL
          AND (expires_at IS NULL OR expires_at > :now)
      )
      """, nativeQuery = true)
  boolean hasActiveSharedRoomRestriction(@Param("guestId") long guestId, @Param("now") OffsetDateTime now);
}
