package kkagong.be.domain.notice.repository;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import kkagong.be.domain.notice.entity.Notice;
import kkagong.be.domain.notice.enums.NoticeStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NoticeRepository extends JpaRepository<Notice, Long> {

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

  interface NoticeListRow {
    long getNoticeId();

    String getTitle();

    NoticeStatus getStatus();

    Instant getFirstPublishedAt();

    LocalDateTime getCreatedAt();

    LocalDateTime getLastModifiedAt();
  }
}
