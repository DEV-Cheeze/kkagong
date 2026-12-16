package kkagong.be.domain.sanction.repository;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import kkagong.be.domain.sanction.entity.GuestSanction;
import kkagong.be.domain.sanction.enums.GuestSanctionType;
import org.springframework.data.domain.Pageable;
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

  @Query("""
      SELECT s.type FROM GuestSanction s
      WHERE s.guest.guestId = :guestId AND s.sanctionId <> :endedSanctionId
        AND s.type IN (kkagong.be.domain.sanction.enums.GuestSanctionType.FULL_SERVICE_RESTRICTION,
                       kkagong.be.domain.sanction.enums.GuestSanctionType.SHARED_ROOM_RESTRICTION)
        AND s.appliedAt <= :at AND (s.expiresAt IS NULL OR s.expiresAt > :at)
        AND (s.releaseObservedAt IS NULL OR s.releaseObservedAt > :releaseCutoff)
      ORDER BY CASE WHEN s.type = kkagong.be.domain.sanction.enums.GuestSanctionType.FULL_SERVICE_RESTRICTION
          THEN 0 ELSE 1 END
      """)
  List<GuestSanctionType> findRemainingRestrictionTypes(@Param("guestId") long guestId,
      @Param("endedSanctionId") long endedSanctionId, @Param("at") Instant at,
      @Param("releaseCutoff") Instant releaseCutoff, Pageable pageable);

  @Query("""
      SELECT DISTINCT s.guest.guestId FROM GuestSanction s
      WHERE s.guest IS NOT NULL AND s.releasedAt IS NOT NULL AND s.releaseObservedAt IS NULL
      ORDER BY s.guest.guestId
      """)
  List<Long> findGuestIdsWithPendingManualReleases(Pageable pageable);

  @Query("""
      SELECT s FROM GuestSanction s
      WHERE s.guest.guestId = :guestId AND s.releasedAt IS NOT NULL AND s.releaseObservedAt IS NULL
      ORDER BY CASE WHEN s.type = kkagong.be.domain.sanction.enums.GuestSanctionType.FULL_SERVICE_RESTRICTION
          THEN 0 ELSE 1 END, s.sanctionId
      """)
  List<GuestSanction> findPendingManualReleases(@Param("guestId") long guestId);

  // 같은 게스트의 같은 시각에 끝나는 제한을 하나의 만료 작업으로 조회한다.
  @Query("""
      SELECT DISTINCT s.expiresAt AS expiresAt, s.guest.guestId AS guestId FROM GuestSanction s
      WHERE s.guest IS NOT NULL AND NOT s.expirationChecked AND s.expiresAt <= :now
        AND (s.releasedAt IS NULL OR s.releaseObservedAt >= s.expiresAt)
      ORDER BY s.expiresAt, s.guest.guestId
      """)
  List<DueExpiration> findDueExpirations(@Param("now") Instant now, Pageable pageable);

  @Query("""
      SELECT s FROM GuestSanction s
      WHERE s.guest.guestId = :guestId AND s.expiresAt = :at AND NOT s.expirationChecked
        AND (s.releasedAt IS NULL OR s.releaseObservedAt >= s.expiresAt)
      ORDER BY CASE WHEN s.type = kkagong.be.domain.sanction.enums.GuestSanctionType.FULL_SERVICE_RESTRICTION
          THEN 0 ELSE 1 END, s.sanctionId
      """)
  List<GuestSanction> findUncheckedExpirations(@Param("guestId") long guestId, @Param("at") Instant at);

  interface DueExpiration {
    Instant getExpiresAt();

    long getGuestId();
  }
}
