package kkagong.be.domain.admin.repository;

import java.time.LocalDate;
import kkagong.be.domain.admin.entity.DailyGuestRevisit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DailyGuestRevisitRepository extends JpaRepository<DailyGuestRevisit, LocalDate> {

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
