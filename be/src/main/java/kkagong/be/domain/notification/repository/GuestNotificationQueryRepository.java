package kkagong.be.domain.notification.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import kkagong.be.domain.notification.dto.response.GuestNotificationListResponse.InquirySource;
import kkagong.be.domain.notification.dto.response.GuestNotificationListResponse.NoticeSource;
import kkagong.be.domain.notification.dto.response.GuestNotificationListResponse.ReportSource;
import kkagong.be.domain.notification.dto.response.GuestNotificationListResponse.SanctionSource;
import kkagong.be.domain.notification.dto.response.GuestNotificationListResponse.Source;
import kkagong.be.domain.notification.enums.GuestNotificationType;
import kkagong.be.domain.report.enums.ReportResultType;
import kkagong.be.domain.sanction.enums.GuestAccessScope;
import kkagong.be.domain.sanction.enums.GuestSanctionType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class GuestNotificationQueryRepository {

  private final NamedParameterJdbcTemplate jdbc;

  public List<NotificationRow> findOwnedNotifications(long guestId, Instant now, long offset, int limit) {
    // 개인·공용 알림을 함께 페이지 처리한 뒤 여전히 열람할 수 있는 원본만 연결한다.
    return jdbc.query("""
        WITH notification_page AS (
          SELECT * FROM (
            SELECT id, guest_id, type, source_id, created_at, read_at
            FROM guest_notification
            WHERE guest_id = :guestId AND expires_at > :now
            UNION ALL
            SELECT n.id, :guestId, 'NOTICE_PUBLISHED', n.notice_id, n.created_at, r.read_at
            FROM notice_broadcast_notification n
            LEFT JOIN notice_broadcast_read r ON r.notification_id = n.id AND r.guest_id = :guestId
            WHERE n.expires_at > :now
          ) AS inbox
          ORDER BY created_at DESC, id DESC
          LIMIT :limit OFFSET :offset
        )
        SELECT n.id, n.type, n.created_at, n.read_at, i.id AS inquiry_id, r.id AS report_id,
            CASE WHEN n.type = 'REPORT_RESOLVED' AND r.status = 'RESOLVED' THEN r.result_type END AS result_type,
            CASE WHEN n.type = 'REPORT_RESOLVED' AND r.status = 'RESOLVED' THEN r.public_result END AS public_result,
            s.id AS sanction_id, s.type AS sanction_type,
            CASE WHEN n.type = 'SANCTION_APPLIED' THEN s.expires_at END AS restriction_expires_at,
            CASE WHEN n.type = 'SANCTION_RELEASED' THEN s.access_scope_after_release END AS access_scope_after_release,
            notice.id AS notice_id
        FROM notification_page n
        LEFT JOIN inquiry i ON n.type IN ('INQUIRY_RECEIVED', 'INQUIRY_ANSWERED')
            AND i.id = n.source_id AND i.guest_id = n.guest_id AND i.original_purged_at IS NULL
        LEFT JOIN report r ON n.type IN ('REPORT_RECEIVED', 'REPORT_RESOLVED')
            AND r.id = n.source_id AND r.reporter_guest_id = n.guest_id
            AND r.target_guest_id IS NOT NULL AND r.original_purged_at IS NULL
        LEFT JOIN guest_sanction s ON n.type IN ('SANCTION_APPLIED', 'SANCTION_RELEASED')
            AND s.id = n.source_id AND s.guest_id = n.guest_id
        LEFT JOIN notice ON n.type = 'NOTICE_PUBLISHED'
            AND notice.id = n.source_id AND notice.status = 'PUBLISHED'
        ORDER BY n.created_at DESC, n.id DESC
        """, Map.of("guestId", guestId, "now", now.atOffset(ZoneOffset.UTC), "offset", offset, "limit", limit),
        (row, index) -> new NotificationRow(row.getLong("id"), GuestNotificationType.valueOf(row.getString("type")),
            readInstant(row, "created_at"), readInstant(row, "read_at"), readSource(row)));
  }

  public long countUnread(long guestId, Instant now) {
    return jdbc.queryForObject("""
        SELECT
          (SELECT COUNT(*) FROM guest_notification
           WHERE guest_id = :guestId AND read_at IS NULL AND expires_at > :now)
          +
          (SELECT COUNT(*) FROM notice_broadcast_notification n
           WHERE n.expires_at > :now AND NOT EXISTS (
             SELECT 1 FROM notice_broadcast_read r WHERE r.notification_id = n.id AND r.guest_id = :guestId
           ))
        """, Map.of("guestId", guestId, "now", now.atOffset(ZoneOffset.UTC)), Long.class);
  }

  private static Source readSource(ResultSet row) throws SQLException {
    Long noticeId = row.getObject("notice_id", Long.class);
    if (noticeId != null) {
      return new NoticeSource(noticeId);
    }

    Long inquiryId = row.getObject("inquiry_id", Long.class);
    if (inquiryId != null) {
      return new InquirySource(inquiryId);
    }

    Long reportId = row.getObject("report_id", Long.class);
    if (reportId != null) {
      String resultType = row.getString("result_type");
      return new ReportSource(reportId, resultType == null ? null : ReportResultType.valueOf(resultType),
          row.getString("public_result"));
    }

    Long sanctionId = row.getObject("sanction_id", Long.class);
    if (sanctionId != null) {
      String accessScope = row.getString("access_scope_after_release");
      return new SanctionSource(sanctionId, GuestSanctionType.valueOf(row.getString("sanction_type")),
          readInstant(row, "restriction_expires_at"), accessScope == null ? null : GuestAccessScope.valueOf(accessScope));
    }
    return null;
  }

  private static Instant readInstant(ResultSet row, String column) throws SQLException {
    OffsetDateTime timestamp = row.getObject(column, OffsetDateTime.class);
    return timestamp == null ? null : timestamp.toInstant();
  }

  public record NotificationRow(long id, GuestNotificationType type, Instant createdAt, Instant readAt, Source source) {
  }
}
