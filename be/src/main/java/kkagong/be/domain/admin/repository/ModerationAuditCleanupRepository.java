package kkagong.be.domain.admin.repository;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class ModerationAuditCleanupRepository {

  private final NamedParameterJdbcTemplate jdbc;

  @Transactional
  public int deleteExpiredBatch(AuditTable table, Instant cutoff, int batchSize) {
    // 기한에 도달한 감사 행만 잠가 청크 단위로 삭제한다. 다른 인스턴스가 처리 중인 행은 건너뛴다.
    return jdbc.update("""
        DELETE FROM %1$s
        WHERE id IN (
          SELECT id FROM %1$s WHERE expires_at <= :cutoff
          ORDER BY expires_at, id
          LIMIT :batchSize
          FOR UPDATE SKIP LOCKED
        )
        """.formatted(table.tableName), Map.of("cutoff", cutoff.atOffset(ZoneOffset.UTC), "batchSize", batchSize));
  }

  // D-015 운영 감사 테이블만 정리 대상에 포함한다.
  public enum AuditTable {
    CASE_EVIDENCE("case_evidence_audit"),
    GUEST_SANCTION("guest_sanction_audit"),
    GUEST_DELETION("guest_deletion_audit");

    private final String tableName;

    AuditTable(String tableName) {
      this.tableName = tableName;
    }
  }
}
