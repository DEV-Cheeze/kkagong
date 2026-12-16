package kkagong.be.domain.notice.repository;

import kkagong.be.domain.notice.entity.NoticeLike;
import kkagong.be.domain.notice.entity.id.NoticeLikeId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NoticeLikeRepository extends JpaRepository<NoticeLike, NoticeLikeId> {

  // 복합 기본 키로 중복 등록을 걸러내고 기존 좋아요의 등록 시각을 유지한다.
  @Modifying
  @Query(value = """
      INSERT INTO notice_like (notice_id, guest_id)
      VALUES (:noticeId, :guestId)
      ON CONFLICT (notice_id, guest_id) DO NOTHING
      """, nativeQuery = true)
  void addLike(@Param("noticeId") long noticeId, @Param("guestId") long guestId);

  @Modifying
  @Query("DELETE FROM NoticeLike l WHERE l.id.noticeId = :noticeId AND l.id.guestId = :guestId")
  void removeLike(@Param("noticeId") long noticeId, @Param("guestId") long guestId);

  long countByIdNoticeId(long noticeId);
}
