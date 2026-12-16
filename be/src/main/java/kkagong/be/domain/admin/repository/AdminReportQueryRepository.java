package kkagong.be.domain.admin.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import kkagong.be.domain.admin.dto.response.AdminReportDetailResponse.Incident;
import kkagong.be.domain.admin.dto.response.AdminReportListResponse.ReportItem;
import kkagong.be.domain.admin.dto.response.AdminReportListResponse.Target;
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
      r.id, r.target_guest_id, r.target_nickname, r.type, r.status, r.assignee_operator_id, r.created_at
      """;

  // 번호와 대상 ID는 정확히 일치시키고, 닉네임은 신고 당시 값에 포함된 검색어를 찾는다.
  private static final String SEARCH_CONDITIONS = """
      FROM report r
      WHERE (:reportId IS NULL OR r.id = :reportId)
        AND (:targetGuestId IS NULL OR r.target_guest_id = :targetGuestId)
        AND (:targetNickname = '' OR POSITION(LOWER(:targetNickname) IN LOWER(r.target_nickname)) > 0)
        AND (:type IS NULL OR r.type = :type)
        AND (:status IS NULL OR r.status = :status)
      """;

  private final NamedParameterJdbcTemplate jdbc;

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

    // 목록에는 대상의 당시 닉네임과 현재 참조를 담고 신고 ID 내림차순으로 요청한 범위만 읽는다.
    var reports = jdbc.query("SELECT " + REPORT_SUMMARY_COLUMNS + SEARCH_CONDITIONS + """
        ORDER BY r.id DESC
        LIMIT :limit OFFSET :offset
        """, parameters, (row, index) -> readReportItem(row));

    // 전체 건수가 필요한 페이지에서는 목록과 동일한 조건으로 센다.
    return PageableExecutionUtils.getPage(reports, pageable,
        () -> jdbc.queryForObject("SELECT count(*)\n" + SEARCH_CONDITIONS, parameters, Long.class));
  }

  public Optional<ReportDetailRow> findAccessibleReport(long reportId, long operatorId, boolean administrator) {
    // 조회 시점에 관리자이거나 신고의 현재 담당자인 경우에만 내부 검토 내용까지 읽는다.
    return jdbc.query("SELECT " + REPORT_SUMMARY_COLUMNS + """
        , r.description, r.occurred_at, r.room_id, r.public_task_title, r.internal_review,
          r.result_type, r.public_result, r.assigned_at, r.resolved_at
        FROM report r
        WHERE r.id = :reportId
          AND (:administrator OR r.assignee_operator_id = :operatorId)
        """, Map.of("reportId", reportId, "operatorId", operatorId, "administrator", administrator),
        (row, index) -> {
          var summary = readReportItem(row);
          // 사건 당시의 방과 공개 정보는 신고에 저장한 값으로 구성한다.
          var incident = new Incident(readInstant(row, "occurred_at"), row.getObject("room_id", Long.class),
              summary.target().nickname(), row.getString("public_task_title"));
          String resultType = row.getString("result_type");
          return new ReportDetailRow(summary, incident, row.getString("description"), row.getString("internal_review"),
              resultType == null ? null : ReportResultType.valueOf(resultType), row.getString("public_result"),
              readInstant(row, "assigned_at"), readInstant(row, "resolved_at"));
        }).stream().findFirst();
  }

  private static ReportItem readReportItem(ResultSet row) throws SQLException {
    return new ReportItem(
        row.getLong("id"),
        new Target(row.getObject("target_guest_id", Long.class), row.getString("target_nickname")),
        ReportType.valueOf(row.getString("type")),
        ReportStatus.valueOf(row.getString("status")),
        row.getObject("assignee_operator_id", Long.class),
        readInstant(row, "created_at"));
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
      Instant assignedAt,
      Instant resolvedAt
  ) {
  }
}
