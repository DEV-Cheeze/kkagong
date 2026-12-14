package kkagong.be.domain.admin.repository;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class CommittedFocusStatisticsRepository {

  private final NamedParameterJdbcTemplate jdbc;

  public List<CommittedTotals> summarizeDates(List<LocalDate> dates, long minimumFocusMs) {
    // 게스트·날짜가 복합 키이므로 조건에 맞는 행 하나를 게스트 한 명으로 센다.
    return jdbc.query("""
        SELECT focus_date,
               COUNT(*) FILTER (WHERE total_focus_ms >= :minimumFocusMs) AS qualified_guest_count,
               CAST(COALESCE(SUM(total_focus_ms) FILTER (WHERE total_focus_ms >= :minimumFocusMs), 0)
                   AS BIGINT) AS total_focus_ms,
               MAX(last_modified_at) AS as_of
        FROM daily_focus
        WHERE focus_date IN (:dates)
        GROUP BY focus_date
        ORDER BY focus_date
        """, Map.of("dates", dates, "minimumFocusMs", minimumFocusMs),
        (row, index) -> new CommittedTotals(row.getObject("focus_date", LocalDate.class),
            row.getLong("qualified_guest_count"), row.getLong("total_focus_ms"),
            row.getObject("as_of", OffsetDateTime.class).toInstant()));
  }

  public record CommittedTotals(LocalDate statDate, long qualifiedGuestCount, long totalFocusMs,
                                Instant asOf) {
  }
}
