package kkagong.be.domain.todo.service;

import jakarta.transaction.Transactional;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Optional;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.todo.dto.request.TodoCreateRequest;
import kkagong.be.domain.todo.dto.request.TodoUpdateRequest;
import kkagong.be.domain.todo.dto.response.TodoCreateResponse;
import kkagong.be.domain.todo.dto.response.TodoItemResponse;
import kkagong.be.domain.todo.entity.Todo;
import kkagong.be.domain.todo.repository.TodoRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TodoWriter {

  private static final int MAX_INCOMPLETE_TODOS_PER_DAY = 30;
  private static final ZoneId SEOUL_ZONE = ZoneId.of("Asia/Seoul");

  private final TodoRepository todoRepository;
  private final GuestRepository guestRepository;
  private final Clock clock;

  @Transactional
  public TodoCreateResponse createTodo(Long guestId, TodoCreateRequest request) {
    // 자정이 지나거나 한도에 도달한 뒤에도 같은 생성 요청은 기존 ID를 반환한다.
    Optional<Long> existingTodoId = todoRepository.findTodoIdByGuestIdAndCreateRequestId(
        guestId, request.createRequestId());
    if (existingTodoId.isPresent()) {
      return new TodoCreateResponse(existingTodoId.get());
    }

    // 신규 계획은 서울 기준 오늘·미래에 등록한다. 참고 종료 시각에는 시작 시각이 필요하다.
    LocalDate today = LocalDate.ofInstant(clock.instant(), SEOUL_ZONE);
    LocalDate plannedDate = request.plannedDate() == null ? today : request.plannedDate();
    if (plannedDate.isBefore(today)
        || (request.referenceStartTime() == null && request.referenceEndTime() != null)) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 현재 선택 여부와 관계없이 해당 날짜의 미완료 항목 전체를 한도에 포함한다.
    long incompleteCount =
        todoRepository.countIncompleteByGuestIdAndPlannedDate(guestId, plannedDate);
    if (incompleteCount >= MAX_INCOMPLETE_TODOS_PER_DAY) {
      throw new ErrorException(ErrorCode.TODO_DAILY_LIMIT_EXCEEDED);
    }

    // 목록 끝에 추가한다. 자정을 넘는 참고 시간도 계획 날짜에 한 번 저장한다.
    int sortOrder = Math.incrementExact(todoRepository.findMaxSortOrder(guestId, plannedDate));
    Todo todo = Todo.builder()
        .guest(guestRepository.getReferenceById(guestId))
        .createRequestId(request.createRequestId())
        .title(request.title())
        .plannedDate(plannedDate)
        .sortOrder(sortOrder)
        .referenceStartTime(request.referenceStartTime())
        .referenceEndTime(request.referenceEndTime())
        .build();

    return new TodoCreateResponse(todoRepository.save(todo).getTodoId());
  }

  @Transactional
  public TodoItemResponse updateDetails(Long guestId, Long todoId, TodoUpdateRequest request) {
    // 본인의 할 일 목록에서 항목을 찾고, 결과가 없으면 404로 처리한다.
    Todo todo = todoRepository.findByTodoIdAndGuest_GuestId(todoId, guestId)
        .orElseThrow(() -> new ErrorException(ErrorCode.TODO_NOT_FOUND));

    // 생략한 참고 시간은 기존 값을 사용하고, 전달된 값은 null까지 반영한다.
    LocalTime referenceStartTime = request.isReferenceStartTimePresent()
        ? request.getReferenceStartTime() : todo.getReferenceStartTime();
    LocalTime referenceEndTime = request.isReferenceEndTimePresent()
        ? request.getReferenceEndTime() : todo.getReferenceEndTime();

    // 수정 후의 참고 시간 조합을 검증한다.
    if (isInvalidReferenceTime(referenceStartTime, referenceEndTime)) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    todo.updateTodo(request.getTitle(), referenceStartTime, referenceEndTime);

    return TodoItemResponse.from(todo);
  }

  private boolean isInvalidReferenceTime(LocalTime referenceStartTime, LocalTime referenceEndTime) {
    return referenceStartTime == null && referenceEndTime != null;
  }

}
