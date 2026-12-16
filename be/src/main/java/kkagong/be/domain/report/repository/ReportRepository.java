package kkagong.be.domain.report.repository;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import kkagong.be.domain.report.entity.Report;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReportRepository extends JpaRepository<Report, Long> {

  // 신고자나 대상 중 이미 한쪽이 삭제된 신고도 남은 게스트의 ID로 찾는다.
  @Query(value = """
      SELECT id FROM report
      WHERE reporter_guest_id = :guestId OR target_guest_id = :guestId
      ORDER BY id
      """, nativeQuery = true)
  List<Long> findIdsByRelatedGuestId(@Param("guestId") Long guestId);

  // 같은 신고에 대한 배정 요청을 행 단위로 직렬화한다.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT r FROM Report r WHERE r.reportId = :reportId")
  Optional<Report> findByIdForUpdate(@Param("reportId") Long reportId);
}
