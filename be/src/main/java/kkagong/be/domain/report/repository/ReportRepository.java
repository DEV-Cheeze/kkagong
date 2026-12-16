package kkagong.be.domain.report.repository;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import kkagong.be.domain.report.entity.Report;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReportRepository extends JpaRepository<Report, Long> {

  // 같은 신고에 대한 배정 요청을 행 단위로 직렬화한다.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT r FROM Report r WHERE r.reportId = :reportId")
  Optional<Report> findByIdForUpdate(@Param("reportId") Long reportId);
}
