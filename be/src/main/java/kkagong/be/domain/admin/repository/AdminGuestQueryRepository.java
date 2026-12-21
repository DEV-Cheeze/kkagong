package kkagong.be.domain.admin.repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.enums.CharacterType;
import kkagong.be.domain.guest.enums.DrinkType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface AdminGuestQueryRepository extends Repository<Guest, Long> {

  String ACTIVE_RESTRICTIONS = """
      SELECT 1 FROM GuestSanction s
      WHERE s.guest.guestId = g.guestId AND s.appliedAt <= :now AND s.releasedAt IS NULL
        AND (s.expiresAt IS NULL OR s.expiresAt > :now)
      """;

  // 문의와 제한은 EXISTS로 검사해 여러 행이 있어도 게스트 한 명을 중복 집계하지 않는다.
  String LIST_FILTERS = """
      WHERE g.guestId = COALESCE(:guestId, g.guestId)
        AND (:nickname = '' OR LOCATE(LOWER(:nickname), LOWER(g.nickname)) > 0)
        AND (:hasInquiry IS NULL OR :hasInquiry = CASE WHEN EXISTS (
          SELECT 1 FROM Inquiry i WHERE i.guest.guestId = g.guestId
        ) THEN true ELSE false END)
        AND (:sanctionStatus IS NULL OR :sanctionStatus = CASE
          WHEN EXISTS (
      """ + ACTIVE_RESTRICTIONS + """
            AND s.type = kkagong.be.domain.sanction.enums.GuestSanctionType.FULL_SERVICE_RESTRICTION
          ) THEN 'RESTRICTED'
          WHEN EXISTS (
      """ + ACTIVE_RESTRICTIONS + """
            AND s.type = kkagong.be.domain.sanction.enums.GuestSanctionType.SHARED_ROOM_RESTRICTION
          ) THEN 'PRIVATE_STUDY'
          ELSE 'FULL_ACCESS' END)
      """;

  // 목록에 필요한 필드와 활성 매니저 계정을 한 번에 읽고, 전체 건수는 게스트만 센다.
  @Query(value = """
      SELECT g.guestId AS guestId, g.nickname AS nickname, op.operatorId AS managerOperatorId,
             g.created_at AS createdAt, g.lastSeenAt AS lastSeenAt, g.expiresAt AS expiresAt
      FROM Guest g
      LEFT JOIN OperatorAccount op ON op.guestId = g.guestId AND op.enabled = true
          AND op.role = kkagong.be.domain.admin.enums.OperatorRole.MANAGER
      """ + LIST_FILTERS + """
      ORDER BY g.guestId DESC
      """, countQuery = """
      SELECT COUNT(g)
      FROM Guest g
      """ + LIST_FILTERS)
  Page<GuestListRow> findGuests(@Param("nickname") String nickname, @Param("guestId") Long guestId,
      @Param("hasInquiry") Boolean hasInquiry, @Param("sanctionStatus") String sanctionStatus,
      @Param("now") Instant now, Pageable pageable);

  // 프로필·접속 시각·역할과 집중 대기에 표시할 설정 시간을 한 번에 읽는다.
  @Query("""
      SELECT g.guestId AS guestId, g.nickname AS nickname, op.operatorId AS managerOperatorId,
             g.created_at AS createdAt, g.lastSeenAt AS lastSeenAt, g.expiresAt AS expiresAt,
             g.characterType AS characterType, g.drinkType AS drinkType,
             COALESCE(s.focusSeconds, 1500) AS focusSeconds
      FROM Guest g
      LEFT JOIN g.guestSetting s
      LEFT JOIN OperatorAccount op ON op.guestId = g.guestId AND op.enabled = true
          AND op.role = kkagong.be.domain.admin.enums.OperatorRole.MANAGER
      WHERE g.guestId = :guestId
      """)
  Optional<GuestDetailRow> findGuestDetail(@Param("guestId") Long guestId);

  interface GuestListRow {

    Long getGuestId();

    String getNickname();

    Long getManagerOperatorId();

    LocalDateTime getCreatedAt();

    LocalDateTime getLastSeenAt();

    LocalDateTime getExpiresAt();
  }

  interface GuestDetailRow extends GuestListRow {

    CharacterType getCharacterType();

    DrinkType getDrinkType();

    int getFocusSeconds();
  }
}
