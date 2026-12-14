package kkagong.be.domain.admin.repository;

import java.time.LocalDateTime;
import kkagong.be.domain.guest.entity.Guest;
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

  interface GuestListRow {

    Long getGuestId();

    String getNickname();

    Long getManagerOperatorId();

    LocalDateTime getCreatedAt();

    LocalDateTime getLastSeenAt();

    LocalDateTime getExpiresAt();
  }
}
