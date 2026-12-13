package kkagong.be.domain.admin.repository;

import java.time.Instant;
import java.time.LocalDate;
import kkagong.be.domain.admin.entity.DailyServiceActivityPeak;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DailyServiceActivityPeakRepository
    extends JpaRepository<DailyServiceActivityPeak, LocalDate> {

  // 두 지표를 독립적으로 비교하고, 동률이면 해당 최고값의 가장 이른 관측 시각을 보관한다.
  @Modifying
  @Query("""
      INSERT INTO DailyServiceActivityPeak peak (
          statDate, peakOpenRoomCount, peakOpenRoomAt, peakConnectedGuestCount, peakConnectedGuestAt
      )
      VALUES (:statDate, :openRoomCount, :sampledAt, :connectedGuestCount, :sampledAt)
      ON CONFLICT (statDate) DO UPDATE SET
          peak.peakOpenRoomCount = greatest(peak.peakOpenRoomCount, excluded.peakOpenRoomCount),
          peak.peakOpenRoomAt = CASE
              WHEN excluded.peakOpenRoomCount > peak.peakOpenRoomCount THEN excluded.peakOpenRoomAt
              WHEN excluded.peakOpenRoomCount = peak.peakOpenRoomCount
                  THEN least(peak.peakOpenRoomAt, excluded.peakOpenRoomAt)
              ELSE peak.peakOpenRoomAt
          END,
          peak.peakConnectedGuestCount = greatest(
              peak.peakConnectedGuestCount, excluded.peakConnectedGuestCount),
          peak.peakConnectedGuestAt = CASE
              WHEN excluded.peakConnectedGuestCount > peak.peakConnectedGuestCount
                  THEN excluded.peakConnectedGuestAt
              WHEN excluded.peakConnectedGuestCount = peak.peakConnectedGuestCount
                  THEN least(peak.peakConnectedGuestAt, excluded.peakConnectedGuestAt)
              ELSE peak.peakConnectedGuestAt
          END
      """)
  void includeSample(@Param("statDate") LocalDate statDate,
      @Param("sampledAt") Instant sampledAt, @Param("openRoomCount") int openRoomCount,
      @Param("connectedGuestCount") long connectedGuestCount);

  // 날짜 기본 키를 기준으로 보관 기한이 지난 일별 행을 삭제한다.
  @Modifying
  @Query("""
      DELETE FROM DailyServiceActivityPeak peak WHERE peak.statDate <= :cutoff
      """)
  void deleteThrough(@Param("cutoff") LocalDate cutoff);
}
