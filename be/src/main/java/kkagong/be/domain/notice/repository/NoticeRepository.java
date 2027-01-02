package kkagong.be.domain.notice.repository;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import kkagong.be.domain.notice.entity.Notice;
import kkagong.be.domain.notice.enums.NoticeStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NoticeRepository extends JpaRepository<Notice, Long> {

  String PUBLIC_NOTICE_COLUMNS = """
      n.noticeId AS noticeId, n.title AS title, n.firstPublishedAt AS firstPublishedAt,
      (SELECT COUNT(l) FROM NoticeLike l WHERE l.id.noticeId = n.noticeId) AS likeCount,
      CASE WHEN EXISTS (SELECT 1 FROM NoticeLike l WHERE l.id.noticeId = n.noticeId AND l.id.guestId = :guestId)
          THEN TRUE ELSE FALSE END AS likedByMe,
      n.viewCount AS viewCount,
      CASE WHEN EXISTS (SELECT 1 FROM NoticeRead r WHERE r.noticeId = n.noticeId AND r.guestId = :guestId)
          THEN TRUE ELSE FALSE END AS readByMe
      """;
  String FROM_PUBLISHED_NOTICES = """
      FROM Notice n WHERE n.status = kkagong.be.domain.notice.enums.NoticeStatus.PUBLISHED
      """;

  // 공지별 좋아요 수와 본인 선택 여부를 같은 조회에 담고, 페이지는 게시된 공지만 센다.
  @Query(value = "SELECT " + PUBLIC_NOTICE_COLUMNS + FROM_PUBLISHED_NOTICES + """
      ORDER BY n.firstPublishedAt DESC, n.noticeId DESC
      """, countQuery = "SELECT COUNT(n) " + FROM_PUBLISHED_NOTICES)
  Page<PublishedNoticeRow> findPublishedNotices(@Param("guestId") Long guestId, Pageable pageable);

  // 상세 조회도 같은 게시 조건을 적용해 게시를 내린 공지를 숨긴다.
  @Query("SELECT " + PUBLIC_NOTICE_COLUMNS + ", n.body AS body\n" + FROM_PUBLISHED_NOTICES + """
      AND n.noticeId = :noticeId
      """)
  Optional<PublishedNoticeDetailRow> findPublishedNotice(@Param("noticeId") long noticeId,
      @Param("guestId") Long guestId);

  // 관리자 목록은 본문 없이 상태와 시각만 조회하고, 같은 조건으로 전체 건수를 센다.
  @Query(value = """
      SELECT n.noticeId AS noticeId, n.title AS title, n.status AS status, n.firstPublishedAt AS firstPublishedAt,
          n.created_at AS createdAt, n.lastModified_at AS lastModifiedAt
      FROM Notice n WHERE (:status IS NULL OR n.status = :status)
      ORDER BY n.noticeId DESC
      """, countQuery = """
      SELECT COUNT(n) FROM Notice n WHERE (:status IS NULL OR n.status = :status)
      """)
  Page<NoticeListRow> findAdminNotices(@Param("status") NoticeStatus status, Pageable pageable);

  // 같은 공지에 대한 수정·게시 상태 변경·삭제는 하나의 행 잠금을 사용한다.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT n FROM Notice n WHERE n.noticeId = :noticeId")
  Optional<Notice> findByIdForUpdate(@Param("noticeId") long noticeId);

  @Modifying
  @Query(value = """
      INSERT INTO notice_read (notice_id, guest_id, browser_id)
      VALUES (:noticeId, :guestId, :browserId)
      ON CONFLICT DO NOTHING
      """, nativeQuery = true)
  int insertRead(@Param("noticeId") long noticeId, @Param("guestId") Long guestId,
      @Param("browserId") UUID browserId);

  interface NoticeListRow {
    long getNoticeId();

    String getTitle();

    NoticeStatus getStatus();

    Instant getFirstPublishedAt();

    LocalDateTime getCreatedAt();

    LocalDateTime getLastModifiedAt();
  }

  interface PublishedNoticeRow {
    long getNoticeId();

    String getTitle();

    Instant getFirstPublishedAt();

    long getLikeCount();

    boolean isLikedByMe();

    long getViewCount();

    boolean isReadByMe();
  }

  interface PublishedNoticeDetailRow extends PublishedNoticeRow {
    String getBody();
  }
}
