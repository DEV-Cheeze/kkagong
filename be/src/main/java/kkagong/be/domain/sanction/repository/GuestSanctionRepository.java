package kkagong.be.domain.sanction.repository;

import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.Optional;
import kkagong.be.domain.sanction.entity.GuestSanction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GuestSanctionRepository extends JpaRepository<GuestSanction, Long> {

  // 조치 이력이 같은 신고와 그 신고의 대상 게스트에 모두 연결되어 있는지 확인한다.
  boolean existsByReport_ReportIdAndGuest_GuestId(long reportId, long guestId);

  // 대상 게스트에 속한 조치 행을 잠가 같은 제한의 해제 요청을 직렬화한다.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT s FROM GuestSanction s WHERE s.sanctionId = :sanctionId AND s.guest.guestId = :guestId")
  Optional<GuestSanction> findByGuestIdAndSanctionIdForUpdate(@Param("guestId") long guestId,
      @Param("sanctionId") long sanctionId);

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

  // 중첩된 전체 제한 중 가장 늦게 끝나는 제한을 안내한다. 무기한 제한이 있으면 이를 우선한다.
  @Query(value = """
      SELECT *
      FROM guest_sanction
      WHERE guest_id = :guestId
        AND type = 'FULL_SERVICE_RESTRICTION'
        AND applied_at <= :now
        AND released_at IS NULL
        AND (expires_at IS NULL OR expires_at > :now)
      ORDER BY expires_at DESC NULLS FIRST, id DESC
      LIMIT 1
      """, nativeQuery = true)
  Optional<GuestSanction> findActiveFullServiceRestriction(@Param("guestId") long guestId,
      @Param("now") OffsetDateTime now);
}
