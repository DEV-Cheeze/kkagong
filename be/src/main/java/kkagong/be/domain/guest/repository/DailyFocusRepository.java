package kkagong.be.domain.guest.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import kkagong.be.domain.guest.entity.DailyFocus;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DailyFocusRepository extends JpaRepository<DailyFocus, DailyFocusId> {

  // 해당 게스트의 날짜별 DB 반영분을 한 번에 읽는다.
  List<DailyFocus> findAllById_GuestId(Long guestId);

  @Query("""
      SELECT COALESCE(focus.totalFocusMs, 0L)
      FROM Guest guest
      LEFT JOIN DailyFocus focus ON focus.id.guestId = guest.guestId AND focus.id.focusDate = :focusDate
      WHERE guest.guestId = :guestId
      """)
  Optional<Long> findTotalMsForGuest(@Param("guestId") Long guestId,
      @Param("focusDate") LocalDate focusDate);

  @Modifying
  @Query(value = """
      INSERT INTO daily_focus (guest_id, focus_date, total_focus_ms)
      SELECT v."guestId", v."focusDate", v."totalMs"
      FROM jsonb_to_recordset(CAST(:rowsJson AS jsonb))
               AS v("guestId" bigint, "focusDate" date, "totalMs" bigint)
      ON CONFLICT (guest_id, focus_date) DO UPDATE
          SET total_focus_ms   = EXCLUDED.total_focus_ms,
              last_modified_at = CURRENT_TIMESTAMP
      WHERE daily_focus.total_focus_ms < EXCLUDED.total_focus_ms
    """, nativeQuery = true)
  int upsertAllDailyFocuses(@Param("rowsJson") String rowsJson);

}
