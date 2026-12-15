package kkagong.be.domain.admin.repository;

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

  // 목록에 필요한 필드와 활성 매니저 계정을 한 번에 읽고, 전체 건수는 게스트만 센다.
  @Query(value = """
      SELECT g.guestId AS guestId, g.nickname AS nickname, op.operatorId AS managerOperatorId,
             g.created_at AS createdAt, g.lastSeenAt AS lastSeenAt, g.expiresAt AS expiresAt
      FROM Guest g
      LEFT JOIN OperatorAccount op ON op.guestId = g.guestId AND op.enabled = true
          AND op.role = kkagong.be.domain.admin.enums.OperatorRole.MANAGER
      WHERE g.guestId = COALESCE(:guestId, g.guestId)
        AND (:nickname = '' OR LOCATE(LOWER(:nickname), LOWER(g.nickname)) > 0)
      ORDER BY g.guestId DESC
      """, countQuery = """
      SELECT COUNT(g)
      FROM Guest g
      WHERE g.guestId = COALESCE(:guestId, g.guestId)
        AND (:nickname = '' OR LOCATE(LOWER(:nickname), LOWER(g.nickname)) > 0)
      """)
  Page<GuestListRow> findGuests(@Param("nickname") String nickname, @Param("guestId") Long guestId,
      Pageable pageable);

  // 프로필·접속 시각·역할과 집중 대기에 표시할 설정 시간을 한 번에 읽는다.
  @Query("""
      SELECT g.guestId AS guestId, g.nickname AS nickname, op.operatorId AS managerOperatorId,
             g.created_at AS createdAt, g.lastSeenAt AS lastSeenAt, g.expiresAt AS expiresAt,
             g.characterType AS characterType, g.drinkType AS drinkType,
             COALESCE(s.focusMinutes, 25) AS focusMinutes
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

    int getFocusMinutes();
  }
}
