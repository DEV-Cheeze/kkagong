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

  // 날짜와 저장 합계만 읽어 재조회할 때도 영속성 컨텍스트의 이전 엔티티에 의존하지 않는다.
  @Query("""
      SELECT focus.id.focusDate AS focusDate, focus.totalFocusMs AS totalFocusMs
      FROM DailyFocus focus
      WHERE focus.id.guestId = :guestId
      """)
  List<SavedFocusRow> findSavedTotalsByGuestId(@Param("guestId") Long guestId);

  @Query("""
      SELECT focus.id.focusDate AS focusDate, focus.totalFocusMs AS totalFocusMs
      FROM DailyFocus focus
      WHERE focus.id.guestId = :guestId AND focus.id.focusDate BETWEEN :from AND :to
      """)
  List<SavedFocusRow> findSavedTotalsBetween(@Param("guestId") long guestId,
      @Param("from") LocalDate from, @Param("to") LocalDate to);

  // 접수일의 저장분만 조회해 기록이 없는 날짜와 0으로 저장된 날짜를 구분한다.
  @Query("""
      SELECT focus.totalFocusMs
      FROM DailyFocus focus
      WHERE focus.id.guestId = :guestId AND focus.id.focusDate = :focusDate
      """)
  Optional<Long> findSavedTotalMsByGuestIdAndFocusDate(@Param("guestId") Long guestId,
      @Param("focusDate") LocalDate focusDate);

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

  interface SavedFocusRow {

    LocalDate getFocusDate();

    long getTotalFocusMs();
  }

}
