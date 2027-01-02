package kkagong.be.domain.notification.repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import kkagong.be.domain.notification.enums.GuestNotificationType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class GuestNotificationRepository {

  private final NamedParameterJdbcTemplate jdbc;

  @Transactional(propagation = Propagation.MANDATORY)
  public void saveNoticeBroadcast(long noticeId, Instant publishedAt) {
    jdbc.update("""
        INSERT INTO notice_broadcast_notification (notice_id, created_at)
        VALUES (:noticeId, :publishedAt)
        ON CONFLICT (notice_id) DO NOTHING
        """, Map.of("noticeId", noticeId, "publishedAt", publishedAt.atOffset(ZoneOffset.UTC)));
  }

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void saveIfAbsent(long guestId, GuestNotificationType type, long sourceId, Instant createdAt) {
    // 수신자 삭제와 삽입을 같은 게스트 행으로 조율한다. 이미 삭제됐다면 SELECT 결과가 없다.
    // 중복 이벤트는 V32의 유니크 제약으로 무시해 기존 읽음 상태와 생성 시각을 보존한다.
    jdbc.update("""
        WITH existing_guest AS (
          SELECT guest_id FROM guest WHERE guest_id = :guestId FOR KEY SHARE
        )
        INSERT INTO guest_notification (guest_id, type, source_id, created_at)
        SELECT guest_id, :type, :sourceId, :createdAt FROM existing_guest
        ON CONFLICT (guest_id, type, source_id) DO NOTHING
        """, Map.of("guestId", guestId, "type", type.name(), "sourceId", sourceId,
        "createdAt", createdAt.atOffset(ZoneOffset.UTC)));
  }

  public Optional<Instant> markRead(long guestId, long notificationId, Instant now) {
    var parameters = Map.of("guestId", guestId, "id", notificationId, "now", now.atOffset(ZoneOffset.UTC));

    // 소유권과 만료 여부를 확인하면서 최초 읽음 시각을 한 번만 저장한다.
    var updated = jdbc.query("""
        UPDATE guest_notification
        SET read_at = GREATEST(created_at, :now)
        WHERE id = :id AND guest_id = :guestId AND expires_at > :now AND read_at IS NULL
        RETURNING read_at
        """, parameters, (row, index) -> row.getObject("read_at", OffsetDateTime.class).toInstant());

    // 재요청이나 다른 탭이 먼저 저장한 경우에는 기존 시각을 그대로 반환한다.
    return updated.stream().findFirst().or(() -> jdbc.query("""
        SELECT read_at FROM guest_notification
        WHERE id = :id AND guest_id = :guestId AND expires_at > :now AND read_at IS NOT NULL
        """, parameters, (row, index) -> row.getObject("read_at", OffsetDateTime.class).toInstant())
        .stream().findFirst());
  }

  public Optional<Instant> markBroadcastRead(long guestId, long notificationId, Instant now) {
    var parameters = Map.of("guestId", guestId, "id", notificationId, "now", now.atOffset(ZoneOffset.UTC));
    // 정리 배치나 계정 삭제와 겹쳐도 읽음 기록의 대상이 삽입 중 사라지지 않게 한다.
    var inserted = jdbc.query("""
        WITH target AS (
          SELECT id, created_at FROM notice_broadcast_notification
          WHERE id = :id AND expires_at > :now FOR KEY SHARE
        ), recipient AS (
          SELECT guest_id FROM guest WHERE guest_id = :guestId FOR KEY SHARE
        )
        INSERT INTO notice_broadcast_read (notification_id, guest_id, read_at)
        SELECT target.id, recipient.guest_id, GREATEST(target.created_at, :now)
        FROM target CROSS JOIN recipient
        ON CONFLICT (notification_id, guest_id) DO NOTHING
        RETURNING read_at
        """, parameters, (row, index) -> row.getObject("read_at", OffsetDateTime.class).toInstant());
    // 별도 조회에서는 먼저 커밋된 다른 탭의 읽음 시각도 확인할 수 있다.
    return inserted.stream().findFirst().or(() -> jdbc.query("""
        SELECT r.read_at FROM notice_broadcast_read r
        JOIN notice_broadcast_notification n ON n.id = r.notification_id
        WHERE r.notification_id = :id AND r.guest_id = :guestId AND n.expires_at > :now
        """, parameters, (row, index) -> row.getObject("read_at", OffsetDateTime.class).toInstant())
        .stream().findFirst());
  }

  @Transactional
  public void deleteExpired(Instant cutoff) {
    // 읽음 여부와 관계없이 생성 시각으로 산출된 만료 기한에 도달한 알림만 삭제한다.
    jdbc.update("DELETE FROM guest_notification WHERE expires_at <= :cutoff",
        Map.of("cutoff", cutoff.atOffset(ZoneOffset.UTC)));
    jdbc.update("DELETE FROM notice_broadcast_notification WHERE expires_at <= :cutoff",
        Map.of("cutoff", cutoff.atOffset(ZoneOffset.UTC)));
  }
}
