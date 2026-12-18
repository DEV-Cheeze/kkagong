package kkagong.be.domain.admin.repository;

import java.time.Instant;
import kkagong.be.domain.admin.entity.ServiceActivitySample;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ServiceActivitySampleRepository
    extends JpaRepository<ServiceActivitySample, Instant> {

  // 같은 분에 다시 실행되면 먼저 저장한 표본을 유지한다.
  @Modifying
  @Query("""
      INSERT INTO ServiceActivitySample (sampledAt, openRoomCount, connectedGuestCount)
      VALUES (:sampledAt, :openRoomCount, :connectedGuestCount)
      ON CONFLICT DO NOTHING
      """)
  int insertIfAbsent(@Param("sampledAt") Instant sampledAt,
      @Param("openRoomCount") int openRoomCount,
      @Param("connectedGuestCount") long connectedGuestCount);

  // 분 단위 기본 키로 보관 기한이 지난 표본을 일괄 삭제한다.
  @Modifying
  @Query("""
      DELETE FROM ServiceActivitySample sample WHERE sample.sampledAt <= :cutoff
      """)
  int deleteExpiredSamples(@Param("cutoff") Instant cutoff);
}
