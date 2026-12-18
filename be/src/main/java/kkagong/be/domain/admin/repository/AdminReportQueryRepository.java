package kkagong.be.domain.admin.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import kkagong.be.domain.admin.dto.response.AdminReportDetailResponse.Incident;
import kkagong.be.domain.admin.dto.response.AdminReportListResponse.ReportItem;
import kkagong.be.domain.admin.dto.response.AdminReportListResponse.Target;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention;
import kkagong.be.domain.report.enums.ReportResultType;
import kkagong.be.domain.report.enums.ReportStatus;
import kkagong.be.domain.report.enums.ReportType;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class AdminReportQueryRepository {

  private static final String REPORT_SUMMARY_COLUMNS = """
      r.id, r.target_guest_id, r.type, r.status, r.assignee_operator_id, r.created_at, r.resolved_at,
      (r.reporter_guest_id IS NULL OR r.target_guest_id IS NULL) AS account_deleted
      """;

  // 신고 번호로는 삭제된 계정의 사건도 찾고, 닉네임 검색에는 계정이 있는 대상만 포함한다.
  private static final String SEARCH_CONDITIONS = """
      FROM report r
      WHERE (:reportId IS NULL OR r.id = :reportId)
        AND (:targetGuestId IS NULL OR r.target_guest_id = :targetGuestId)
        AND (:targetNickname = '' OR (r.target_guest_id IS NOT NULL
          AND POSITION(LOWER(:targetNickname) IN LOWER(r.target_nickname)) > 0))
        AND (:type IS NULL OR r.type = :type)
        AND (:status IS NULL OR r.status = :status)
      """;

  private final NamedParameterJdbcTemplate jdbc;
  private final Clock clock;

  public Page<ReportItem> findReports(Long reportId, Long targetGuestId, String targetNickname,
      ReportType type, ReportStatus status, Pageable pageable) {
    var parameters = new MapSqlParameterSource()
        .addValue("reportId", reportId, Types.BIGINT)
        .addValue("targetGuestId", targetGuestId, Types.BIGINT)
        .addValue("targetNickname", targetNickname)
        .addValue("type", type == null ? null : type.name(), Types.VARCHAR)
        .addValue("status", status == null ? null : status.name(), Types.VARCHAR)
        .addValue("limit", pageable.getPageSize())
        .addValue("offset", pageable.getOffset());

    // 삭제된 대상은 신고 당시 닉네임도 가리고, 신고 ID 내림차순으로 페이지를 읽는다.
    var reports = jdbc.query("SELECT " + REPORT_SUMMARY_COLUMNS + """
        , CASE WHEN r.target_guest_id IS NOT NULL THEN r.target_nickname END AS target_nickname
        """ + SEARCH_CONDITIONS + """
        ORDER BY r.id DESC
        LIMIT :limit OFFSET :offset
        """, parameters, (row, index) -> readReportItem(row,
        new Target(row.getObject("target_guest_id", Long.class), row.getString("target_nickname"))));

    // 전체 건수가 필요한 페이지에서는 목록과 동일한 조건으로 센다.
    return PageableExecutionUtils.getPage(reports, pageable,
        () -> jdbc.queryForObject("SELECT count(*)\n" + SEARCH_CONDITIONS, parameters, Long.class));
  }

  public Optional<ReportDetailRow> findAccessibleReport(long reportId, long operatorId, boolean administrator) {
    // 관리자 또는 현재 담당자의 요청에서만 신고 원문과 보관 승인 기한을 함께 읽는다.
    return jdbc.query("SELECT " + REPORT_SUMMARY_COLUMNS + """
        , r.description, r.occurred_at, r.room_id, r.target_nickname, r.public_task_title, r.internal_review,
          r.result_type, r.public_result, r.assigned_at, r.original_purged_at, retention.purge_at AS approved_purge_at
        FROM report r
        LEFT JOIN case_evidence_retention retention ON retention.report_id = r.id AND retention.decision = 'APPROVED'
        WHERE r.id = :reportId
          AND (:administrator OR r.assignee_operator_id = :operatorId)
        """, Map.of("reportId", reportId, "operatorId", operatorId, "administrator", administrator),
        (row, index) -> {
          // 기한이 지난 원문과 사건 당시 식별정보를 가리고 상태·처리 유형·시각은 유지한다.
          boolean originalReadable = readInstant(row, "original_purged_at") == null
              && CaseEvidenceRetention.allowsReadAt(row.getBoolean("account_deleted"), readInstant(row, "resolved_at"),
                  readInstant(row, "approved_purge_at"), clock.instant());
          var target = originalReadable
              ? new Target(row.getObject("target_guest_id", Long.class), row.getString("target_nickname"))
              : new Target(null, null);
          var summary = readReportItem(row, target);
          var incident = new Incident(readInstant(row, "occurred_at"),
              originalReadable ? row.getObject("room_id", Long.class) : null,
              target.nickname(), originalReadable ? row.getString("public_task_title") : null);
          String resultType = row.getString("result_type");
          return new ReportDetailRow(summary, incident, originalReadable ? row.getString("description") : null,
              originalReadable ? row.getString("internal_review") : null,
              resultType == null ? null : ReportResultType.valueOf(resultType),
              originalReadable ? row.getString("public_result") : null, readInstant(row, "assigned_at"));
        }).stream().findFirst();
  }

  private static ReportItem readReportItem(ResultSet row, Target target) throws SQLException {
    return new ReportItem(
        row.getLong("id"),
        target,
        ReportType.valueOf(row.getString("type")),
        ReportStatus.valueOf(row.getString("status")),
        row.getObject("assignee_operator_id", Long.class),
        readInstant(row, "created_at"),
        readInstant(row, "resolved_at"),
        row.getBoolean("account_deleted"));
  }

  private static Instant readInstant(ResultSet row, String columnName) throws SQLException {
    var timestamp = row.getObject(columnName, OffsetDateTime.class);
    return timestamp == null ? null : timestamp.toInstant();
  }

  public record ReportDetailRow(
      ReportItem summary,
      Incident incident,
      String description,
      String internalReview,
      ReportResultType resultType,
      String publicResult,
      Instant assignedAt
  ) {
  }
}
