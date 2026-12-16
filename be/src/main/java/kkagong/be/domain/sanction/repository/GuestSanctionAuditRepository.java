package kkagong.be.domain.sanction.repository;

import java.time.Instant;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.sanction.entity.GuestSanctionAudit;
import kkagong.be.domain.sanction.entity.GuestSanctionAudit.Action;
import kkagong.be.domain.sanction.enums.GuestSanctionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GuestSanctionAuditRepository extends JpaRepository<GuestSanctionAudit, Long> {

  // 감사 유효기간을 목록과 건수에 동일하게 적용하고 삭제로 해제된 참조가 있어도 이력은 남긴다.
  @Query(value = """
      SELECT a.id AS auditId, s.sanctionId AS sanctionId, g.guestId AS guestId, r.reportId AS reportId,
          s.type AS type, a.action AS action, a.actorOperatorId AS actorOperatorId, a.actorRole AS actorRole,
          a.reason AS reason, a.createdAt AS createdAt, s.appliedAt AS appliedAt, s.expiresAt AS expiresAt
      FROM GuestSanctionAudit a JOIN a.sanction s LEFT JOIN s.guest g LEFT JOIN s.report r
      WHERE a.expiresAt > :now AND (:guestId IS NULL OR g.guestId = :guestId)
        AND (:reportId IS NULL OR r.reportId = :reportId)
      ORDER BY a.createdAt DESC, a.id DESC
      """, countQuery = """
      SELECT COUNT(a)
      FROM GuestSanctionAudit a JOIN a.sanction s LEFT JOIN s.guest g LEFT JOIN s.report r
      WHERE a.expiresAt > :now AND (:guestId IS NULL OR g.guestId = :guestId)
        AND (:reportId IS NULL OR r.reportId = :reportId)
      """)
  Page<HistoryRow> findHistory(@Param("guestId") Long guestId, @Param("reportId") Long reportId,
      @Param("now") Instant now, Pageable pageable);

  interface HistoryRow {
    long getAuditId();

    long getSanctionId();

    Long getGuestId();

    Long getReportId();

    GuestSanctionType getType();

    Action getAction();

    long getActorOperatorId();

    OperatorRole getActorRole();

    String getReason();

    Instant getCreatedAt();

    Instant getAppliedAt();

    Instant getExpiresAt();
  }
}
