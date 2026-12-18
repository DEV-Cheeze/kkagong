package kkagong.be.domain.admin.repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import kkagong.be.domain.admin.dto.response.AdminIpBlockHistoryResponse.AuditItem;
import kkagong.be.domain.admin.dto.response.AdminIpBlockResponse;
import kkagong.be.domain.admin.enums.OperatorRole;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@Profile("postgresql")
@RequiredArgsConstructor
public class IpBlockRepository {

  private static final String SELECT_ACTIVE_EXPIRATION = """
      SELECT expires_at FROM ip_block
      WHERE ip_address = CAST(:ipAddress AS inet)
        AND released_at IS NULL AND started_at <= :now AND expires_at > :now
      ORDER BY expires_at DESC
      LIMIT 1
      """;
  private static final String SELECT_STOMP_BLOCK_STATUS = """
      SELECT (%s) AS active_expiration, COALESCE((
        SELECT id FROM ip_block WHERE ip_address = CAST(:ipAddress AS inet)
        ORDER BY id DESC LIMIT 1
      ), 0) AS latest_block_id
      """.formatted(SELECT_ACTIVE_EXPIRATION);

  private static final RowMapper<AdminIpBlockResponse> BLOCK_ROW = (row, index) -> {
    OffsetDateTime releasedAt = row.getObject("released_at", OffsetDateTime.class);
    return new AdminIpBlockResponse(row.getLong("id"), row.getString("ip_address"),
        row.getObject("started_at", OffsetDateTime.class).toInstant(),
        row.getObject("expires_at", OffsetDateTime.class).toInstant(),
        releasedAt == null ? null : releasedAt.toInstant());
  };

  private final NamedParameterJdbcTemplate jdbc;

  public Optional<Instant> findActiveExpiration(String ipAddress, Instant now) {
    return jdbc.query(SELECT_ACTIVE_EXPIRATION, blockCheckParameters(ipAddress, now),
        (row, index) -> row.getObject("expires_at", OffsetDateTime.class).toInstant()).stream().findFirst();
  }

  public StompBlockStatus findStompBlockStatus(String ipAddress, Instant now) {
    // 핸드셰이크의 차단 여부와 마지막 규칙 ID를 같은 DB 스냅샷에서 읽는다.
    return jdbc.queryForObject(SELECT_STOMP_BLOCK_STATUS, blockCheckParameters(ipAddress, now),
        (row, index) -> new StompBlockStatus(row.getLong("latest_block_id"),
            Optional.ofNullable(row.getObject("active_expiration", OffsetDateTime.class))
                .map(OffsetDateTime::toInstant)));
  }

  private static Map<String, Object> blockCheckParameters(String ipAddress, Instant now) {
    // PostgreSQL 저장 정밀도로 내림해 정확히 만료 시각에 도달한 규칙부터 제외한다.
    OffsetDateTime checkedAt = now.truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC);
    return Map.of("ipAddress", ipAddress, "now", checkedAt);
  }

  public Page<AuditItem> findHistory(Pageable pageable) {
    // 조치 당시의 감사 값을 사용하고 처리 시각이 같으면 ID로 순서를 정한다.
    var audits = jdbc.query("""
        SELECT id, ip_block_id, actor_operator_id, actor_role, action, reason, created_at,
            previous_blocked, new_blocked, previous_expires_at, new_expires_at
        FROM ip_block_audit
        ORDER BY created_at DESC, id DESC
        LIMIT :limit OFFSET :offset
        """, Map.of("limit", pageable.getPageSize(), "offset", pageable.getOffset()), (row, index) -> {
      OffsetDateTime previousExpiresAt = row.getObject("previous_expires_at", OffsetDateTime.class);
      return new AuditItem(row.getLong("id"), row.getLong("ip_block_id"), row.getLong("actor_operator_id"),
          row.getString("actor_role"), row.getString("action"), row.getString("reason"),
          row.getObject("created_at", OffsetDateTime.class).toInstant(), row.getBoolean("previous_blocked"),
          row.getBoolean("new_blocked"), previousExpiresAt == null ? null : previousExpiresAt.toInstant(),
          row.getObject("new_expires_at", OffsetDateTime.class).toInstant());
    });
    return PageableExecutionUtils.getPage(audits, pageable,
        () -> jdbc.queryForObject("SELECT count(*) FROM ip_block_audit", Map.of(), Long.class));
  }

  public void lockAddressForCreation(String ipAddress) {
    // 첫 차단은 잠글 행이 없으므로 주소를 키로 사용하고 트랜잭션이 끝날 때 잠금을 해제한다.
    jdbc.execute("""
        SELECT pg_advisory_xact_lock(hashtext('ip_block'), hashtext(host(CAST(:ipAddress AS inet))))
        """, Map.of("ipAddress", ipAddress), statement -> {
      statement.execute();
      return null;
    });
  }

  public Optional<AdminIpBlockResponse> insertUnlessActive(String ipAddress, Instant startedAt,
      Instant expiresAt) {
    // 주소 잠금을 획득한 뒤 활성 규칙을 확인해 같은 주소의 차단을 한 건으로 유지한다.
    return jdbc.query("""
        INSERT INTO ip_block (ip_address, started_at, expires_at)
        SELECT CAST(:ipAddress AS inet), :startedAt, :expiresAt
        WHERE NOT EXISTS (
          SELECT 1 FROM ip_block
          WHERE ip_address = CAST(:ipAddress AS inet) AND released_at IS NULL AND expires_at > :startedAt
        )
        RETURNING id, host(ip_address) AS ip_address, started_at, expires_at, released_at
        """, Map.of("ipAddress", ipAddress, "startedAt", startedAt.atOffset(ZoneOffset.UTC),
        "expiresAt", expiresAt.atOffset(ZoneOffset.UTC)), BLOCK_ROW).stream().findFirst();
  }

  public Optional<AdminIpBlockResponse> lockForRelease(long blockId) {
    // 다른 해제 요청을 기다린 뒤 대상 규칙의 최신 상태를 읽는다.
    return jdbc.query("""
        SELECT id, host(ip_address) AS ip_address, started_at, expires_at, released_at
        FROM ip_block WHERE id = :blockId FOR UPDATE
        """, Map.of("blockId", blockId), BLOCK_ROW).stream().findFirst();
  }

  public AdminIpBlockResponse release(long blockId, Instant releasedAt) {
    // 예정 만료 시각을 보존하고 수동 해제 시각을 기록한다.
    return jdbc.queryForObject("""
        UPDATE ip_block SET released_at = :releasedAt WHERE id = :blockId
        RETURNING id, host(ip_address) AS ip_address, started_at, expires_at, released_at
        """, Map.of("blockId", blockId, "releasedAt", releasedAt.atOffset(ZoneOffset.UTC)), BLOCK_ROW);
  }

  public void saveAudit(AdminIpBlockResponse block, Long actorOperatorId, OperatorRole actorRole,
      AuditAction action, String reason, Instant createdAt) {
    // 수동 해제는 기존 만료 시각을 보존하므로 전후 만료 시각이 같다.
    jdbc.update("""
        INSERT INTO ip_block_audit (ip_block_id, actor_operator_id, actor_role, action,
            previous_blocked, new_blocked, previous_expires_at, new_expires_at, reason, created_at)
        VALUES (:blockId, :actorOperatorId, :actorRole, :action, :previouslyBlocked,
            NOT :previouslyBlocked, CASE WHEN :previouslyBlocked THEN :expiresAt END, :expiresAt,
            :reason, :createdAt)
        """, Map.of("blockId", block.blockId(), "actorOperatorId", actorOperatorId,
        "actorRole", actorRole.name(), "action", action.name(),
        "previouslyBlocked", action == AuditAction.RELEASE, "expiresAt", block.expiresAt().atOffset(ZoneOffset.UTC),
        "reason", reason, "createdAt", createdAt.atOffset(ZoneOffset.UTC)));
  }

  public record StompBlockStatus(long latestBlockId, Optional<Instant> activeExpiration) {
  }

  public enum AuditAction {
    BLOCK,
    RELEASE
  }
}
