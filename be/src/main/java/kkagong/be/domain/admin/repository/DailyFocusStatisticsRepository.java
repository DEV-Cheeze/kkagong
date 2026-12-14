package kkagong.be.domain.admin.repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import kkagong.be.domain.admin.entity.DailyFocusStatistic;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DailyFocusStatisticsRepository extends JpaRepository<DailyFocusStatistic, LocalDate> {

  @Query("""
      SELECT statistic.statDate FROM DailyFocusStatistic statistic
      WHERE statistic.statDate >= :fromDate AND statistic.statDate < :beforeDate
      """)
  List<LocalDate> findFinalizedDates(@Param("fromDate") LocalDate fromDate,
      @Param("beforeDate") LocalDate beforeDate);

  // 완료된 집계는 최초 확정값을 사용해 배치를 다시 실행해도 값이 변하지 않는다.
  @Modifying
  @Query("""
      INSERT INTO DailyFocusStatistic (statDate, qualifiedGuestCount, totalFocusMs, asOf, finalizedAt)
      VALUES (:statDate, :qualifiedGuestCount, :totalFocusMs, :asOf, :finalizedAt)
      ON CONFLICT DO NOTHING
      """)
  void insertFinalized(@Param("statDate") LocalDate statDate,
      @Param("qualifiedGuestCount") long qualifiedGuestCount, @Param("totalFocusMs") long totalFocusMs,
      @Param("asOf") Instant asOf, @Param("finalizedAt") Instant finalizedAt);

  @Modifying
  @Query("DELETE FROM DailyFocusStatistic statistic WHERE statistic.statDate <= :cutoff")
  void deleteThrough(@Param("cutoff") LocalDate cutoff);
}
