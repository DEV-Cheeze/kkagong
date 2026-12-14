package kkagong.be.domain.admin.repository;

import java.time.LocalDate;
import kkagong.be.domain.admin.entity.DailyGuestRevisit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface DailyGuestRevisitRepository extends JpaRepository<DailyGuestRevisit, LocalDate> {

  // 접속 갱신 트랜잭션이 끝난 뒤 별도 트랜잭션에서 일별 재방문을 기록한다.
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  @Modifying
  @Query("""
      INSERT INTO DailyGuestRevisit revisit (statDate, revisitCount)
      VALUES (:statDate, 1L)
      ON CONFLICT (statDate) DO UPDATE SET revisit.revisitCount = revisit.revisitCount + 1L
      """)
  void increment(@Param("statDate") LocalDate statDate);

  @Modifying
  @Query("""
      DELETE FROM DailyGuestRevisit revisit WHERE revisit.statDate <= :cutoff
      """)
  void deleteThrough(@Param("cutoff") LocalDate cutoff);
}
