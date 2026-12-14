package kkagong.be.domain.admin.repository;

import java.time.LocalDate;
import kkagong.be.domain.admin.entity.DailyGuestIssuance;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DailyGuestIssuanceRepository extends JpaRepository<DailyGuestIssuance, LocalDate> {

  // 같은 날 여러 가입이 커밋되면 DB에서 기존 합계를 원자적으로 증가시킨다.
  @Modifying
  @Query("""
      INSERT INTO DailyGuestIssuance issuance (statDate, issuedCount)
      VALUES (:statDate, 1L)
      ON CONFLICT (statDate) DO UPDATE SET issuance.issuedCount = issuance.issuedCount + 1L
      """)
  void increment(@Param("statDate") LocalDate statDate);

  // 게스트와 별도로 보관한 일별 발급 합계에서 두 종료일의 누적값을 함께 조회한다.
  @Query("""
      SELECT COALESCE(SUM(issuance.issuedCount), 0L) AS currentCount,
             COALESCE(SUM(CASE WHEN issuance.statDate <= :previousEnd
                              THEN issuance.issuedCount ELSE 0L END), 0L) AS previousCount
      FROM DailyGuestIssuance issuance
      WHERE issuance.statDate <= :currentEnd
      """)
  CumulativeIssuedCounts findCumulativeCounts(@Param("currentEnd") LocalDate currentEnd,
      @Param("previousEnd") LocalDate previousEnd);

  interface CumulativeIssuedCounts {

    long getCurrentCount();

    long getPreviousCount();
  }
}
