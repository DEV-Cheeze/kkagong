package kkagong.be.domain.todo.repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kkagong.be.domain.todo.dto.SpecificDateCompletions;
import kkagong.be.domain.todo.dto.TodoListEntry;
import kkagong.be.domain.todo.dto.TodoOrderSnapshot;
import kkagong.be.domain.todo.entity.Todo;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TodoRepository extends JpaRepository<Todo, Long> {

  // 인증된 게스트가 소유한 항목을 할 일 ID로 조회한다.
  Optional<Todo> findByTodoIdAndGuest_GuestId(Long todoId, Long guestId);

  // 요청 날짜의 목록과 현재 할 일을 같은 조회에서 가져온다.
  @Query("""
      SELECT new kkagong.be.domain.todo.dto.TodoListEntry(t,
          CASE WHEN t.todoId = g.currentTodoId AND t.completedAt IS NULL THEN true ELSE false END)
      FROM Todo t
      JOIN t.guest g
      WHERE g.guestId = :guestId
        AND (t.plannedDate = :plannedDate
          OR (t.todoId = g.currentTodoId AND t.completedAt IS NULL))
      ORDER BY t.sortOrder ASC, t.todoId ASC
      """)
  List<TodoListEntry> findTodoListEntries(@Param("guestId") Long guestId,
      @Param("plannedDate") LocalDate plannedDate);

  // 게스트와 생성 요청 키가 모두 같은 기존 행의 ID를 찾는다.
  @Query("""
      SELECT t.todoId FROM Todo t
      WHERE t.guest.guestId = :guestId AND t.createRequestId = :createRequestId
      """)
  Optional<Long> findTodoIdByGuestIdAndCreateRequestId(@Param("guestId") Long guestId,
      @Param("createRequestId") UUID createRequestId);

  // 완료 시각이 비어 있는 항목만 등록 한도에 포함한다.
  @Query("""
      SELECT COUNT(t) FROM Todo t
      WHERE t.guest.guestId = :guestId AND t.plannedDate = :plannedDate AND t.completedAt IS NULL
      """)
  long countIncompleteByGuestIdAndPlannedDate(@Param("guestId") Long guestId,
      @Param("plannedDate") LocalDate plannedDate);

  // 해당 날짜의 마지막 순번을 조회한다. 빈 목록은 첫 순번을 1부터 부여한다.
  @Query("""
      SELECT COALESCE(MAX(t.sortOrder), 0) FROM Todo t
      WHERE t.guest.guestId = :guestId AND t.plannedDate = :plannedDate
      """)
  int findMaxSortOrder(@Param("guestId") Long guestId, @Param("plannedDate") LocalDate plannedDate);

  // 정렬 대상의 ID, 현재 순번, 버전을 한 번에 조회한다.
  @Query("""
      SELECT new kkagong.be.domain.todo.dto.TodoOrderSnapshot(t.todoId, t.sortOrder, t.version)
      FROM Todo t
      JOIN t.guest g
      WHERE g.guestId = :guestId
        AND t.plannedDate = :plannedDate
        AND t.completedAt IS NULL
        AND (g.currentTodoId IS NULL OR t.todoId <> g.currentTodoId)
      """)
  List<TodoOrderSnapshot> findReorderableTodos(@Param("guestId") Long guestId,
      @Param("plannedDate") LocalDate plannedDate);

  // 조회 시점의 버전과 일치하는 항목의 순번, 버전, 수정 시각을 한 번에 갱신한다.
  @Modifying
  @Query(value = """
      UPDATE todo AS t
      SET sort_order = v."sortOrder",
          version = t.version + 1,
          last_modified_at = CURRENT_TIMESTAMP
      FROM jsonb_to_recordset(CAST(:rowsJson AS jsonb))
          AS v("todoId" bigint, "sortOrder" integer, "expectedVersion" integer)
      WHERE t.id = v."todoId"
        AND t.guest_id = :guestId
        AND t.planned_date = :plannedDate
        AND t.completed_at IS NULL
        AND t.version = v."expectedVersion"
      """, nativeQuery = true)
  int updateTodoSortOrders(@Param("guestId") Long guestId,
      @Param("plannedDate") LocalDate plannedDate, @Param("rowsJson") String rowsJson);

  @Query("""
  SELECT t.todoId, t.title, t.completedAt
  FROM Todo t
  WHERE t.guest.guestId = :guestId
  AND t.completedAt >= :dayStart
  AND t.completedAt < :nextDayStart
  ORDER BY t.completedAt DESC, t.todoId DESC
  """)
  List<SpecificDateCompletions> getSpecificDateCompletions(@Param("guestId") Long guestId,
      @Param("dayStart") Instant dayStart,
      @Param("nextDayStart") Instant nextDayStart);

  // 완료 시각 범위는 인덱스로 찾고, 해당 행만 서울 날짜별로 집계한다.
  @Query(value = """
      SELECT CAST(completed_at AT TIME ZONE 'Asia/Seoul' AS date) AS "completionDate",
          COUNT(*) AS "completedCount"
      FROM todo
      WHERE guest_id = :guestId AND completed_at >= :start AND completed_at < :end
      GROUP BY CAST(completed_at AT TIME ZONE 'Asia/Seoul' AS date)
      """, nativeQuery = true)
  List<CompletionDayCount> countCompletionsByDay(@Param("guestId") long guestId,
      @Param("start") Instant start, @Param("end") Instant end);

  interface CompletionDayCount {

    LocalDate getCompletionDate();

    long getCompletedCount();
  }
}
