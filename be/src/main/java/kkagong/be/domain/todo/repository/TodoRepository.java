package kkagong.be.domain.todo.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kkagong.be.domain.todo.entity.Todo;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TodoRepository extends JpaRepository<Todo, Long> {

  // 인증된 게스트가 소유한 항목을 할 일 ID로 조회한다.
  Optional<Todo> findByTodoIdAndGuest_GuestId(Long todoId, Long guestId);

  // 본인의 계획 날짜로 조회하고, 같은 순번에서는 할 일 ID로 순서를 고정한다.
  @Query("""
      SELECT t FROM Todo t
      WHERE t.guest.guestId = :guestId AND t.plannedDate = :plannedDate
      ORDER BY t.sortOrder ASC, t.todoId ASC
      """)
  List<Todo> findAllByGuestIdAndPlannedDate(@Param("guestId") Long guestId,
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
}
