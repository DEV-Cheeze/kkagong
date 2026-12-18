package kkagong.be.domain.todo.service;

import jakarta.transaction.Transactional;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.room.event.CurrentTaskTitleHidden;
import kkagong.be.domain.todo.dto.SpecificDateCompletions;
import kkagong.be.domain.todo.dto.TodoOrderSnapshot;
import kkagong.be.domain.todo.dto.request.TodoCreateRequest;
import kkagong.be.domain.todo.dto.request.TodoMoveRequest;
import kkagong.be.domain.todo.dto.request.TodoOrderRequest;
import kkagong.be.domain.todo.dto.request.TodoUpdateRequest;
import kkagong.be.domain.todo.dto.response.TodoCompletionListResponse;
import kkagong.be.domain.todo.dto.response.TodoCreateResponse;
import kkagong.be.domain.todo.dto.response.TodoItemResponse;
import kkagong.be.domain.todo.dto.response.TodoMoveResponse;
import kkagong.be.domain.todo.entity.Todo;
import kkagong.be.domain.todo.repository.TodoRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
public class TodoWriter {

  private static final int MAX_INCOMPLETE_TODOS_PER_DAY = 30;
  private static final ZoneId SEOUL_ZONE = ZoneId.of("Asia/Seoul");

  private final TodoRepository todoRepository;
  private final GuestRepository guestRepository;
  private final Clock clock;
  private final ObjectMapper objectMapper;
  private final ApplicationEventPublisher events;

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

    validateDailyLimit(guestId, plannedDate);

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
    Todo todo = findOwnedTodo(guestId, todoId);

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

  @Transactional
  public TodoMoveResponse movePlannedDate(Long guestId, Long todoId, LocalDate plannedDate) {
    // 본인이 소유한 미완료 항목만 이동할 수 있다.
    Todo todo = findOwnedTodo(guestId, todoId);
    if (todo.getCompletedAt() != null) {
      throw new ErrorException(ErrorCode.TODO_COMPLETED_MOVE_NOT_ALLOWED);
    }

    // 요청한 날짜를 서울 기준 오늘과 비교한다.
    LocalDate today = LocalDate.ofInstant(clock.instant(), SEOUL_ZONE);
    if (plannedDate == null || plannedDate.isBefore(today)) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 날짜가 바뀔 때 대상 목록의 한도를 검증하고 마지막 순번 다음에 배치한다.
    if (!plannedDate.equals(todo.getPlannedDate())) {
      validateDailyLimit(guestId, plannedDate);
      int sortOrder = Math.incrementExact(todoRepository.findMaxSortOrder(guestId, plannedDate));
      todo.movePlannedDate(plannedDate, sortOrder);
    }

    return new TodoMoveResponse(todo.getTodoId(), todo.getPlannedDate());
  }

  @Transactional
  public void moveTodoOrder(Long guestId, TodoOrderRequest request) {
    List<Long> requestedTodoIds = request.todoIds();
    Set<Long> requestedIds = new HashSet<>(requestedTodoIds);
    if (requestedIds.size() != requestedTodoIds.size()) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 조회 결과의 Long 타입 ID로 요청이 전체 정렬 대상과 일치하는지 검증한다.
    LocalDate plannedDate = request.plannedDate();
    Map<Long, TodoOrderSnapshot> todosById = todoRepository.findReorderableTodos(guestId, plannedDate)
        .stream()
        .collect(Collectors.toMap(TodoOrderSnapshot::todoId, Function.identity()));
    if (!requestedIds.equals(todosById.keySet())) {
      throw new ErrorException(ErrorCode.TODO_ORDER_LIST_MISMATCH);
    }

    // 일반 목록의 기존 순번만 재사용해 현재 선택된 항목의 자리를 보존한다.
    List<Integer> availableSortOrders = todosById.values().stream()
        .map(TodoOrderSnapshot::sortOrder)
        .sorted()
        .toList();

    List<TodoOrderUpdate> updates = new ArrayList<>();
    for (int index = 0; index < requestedTodoIds.size(); index++) {
      TodoOrderSnapshot todo = todosById.get(requestedTodoIds.get(index));
      int sortOrder = availableSortOrders.get(index);
      if (todo.sortOrder() != sortOrder) {
        updates.add(new TodoOrderUpdate(todo.todoId(), sortOrder, todo.version()));
      }
    }
    if (updates.isEmpty()) {
      return;
    }

    // 버전이 바뀐 행이 있으면 이번 순서 변경 전체를 롤백한다.
    int updatedCount = todoRepository.updateTodoSortOrders(
        guestId, plannedDate, objectMapper.writeValueAsString(updates));
    if (updatedCount != updates.size()) {
      throw new ErrorException(ErrorCode.TODO_ORDER_CONFLICT);
    }
  }

  @Transactional
  public void selectCurrentTodo(Long guestId, Long todoId) {
    // 소유권과 미완료 상태를 확인한 뒤 현재 슬롯의 ID를 저장한다.
    Todo todo = findOwnedTodo(guestId, todoId);
    if (todo.getCompletedAt() != null) {
      throw new ErrorException(ErrorCode.TODO_COMPLETED_SELECT_NOT_ALLOWED);
    }

    todo.getGuest().selectCurrentTodo(todo.getTodoId());
  }

  @Transactional
  public void clearCurrentTodo(Long guestId) {
    Guest guest = guestRepository.findById(guestId)
        .orElseThrow(() -> new ErrorException(ErrorCode.GUEST_NOT_FOUND));
    // 실제로 선택된 할 일이 있을 때만 슬롯을 비우고 제목 제거를 예약한다.
    if (guest.getCurrentTodoId() != null) {
      clearSelectedTodo(guest);
    }
  }

  @Transactional
  public TodoItemResponse completeTodo(Long guestId, Long todoId) {
    Todo todo = findOwnedTodo(guestId, todoId);

    // 최초 완료 시각을 DB 저장 정밀도에 맞춰 응답과 재조회에서 같은 값으로 사용한다.
    todo.complete(clock.instant().truncatedTo(ChronoUnit.MICROS));

    // 현재 선택된 항목의 완료와 슬롯 해제를 같은 트랜잭션에서 저장한다.
    clearCurrentTodoIfSelected(todo);

    return TodoItemResponse.from(todo);
  }

  @Transactional
  public TodoItemResponse cancelTodoCompletion(Long guestId, Long todoId) {
    Todo todo = findOwnedTodo(guestId, todoId);

    // 완료 취소로 날짜별 미완료 한도를 넘더라도 기존 항목은 미완료로 복구한다.
    todo.cancelCompletion();
    return TodoItemResponse.from(todo);
  }

  @Transactional
  public void deleteTodo(Long guestId, Long todoId) {
    Todo todo = findOwnedTodo(guestId, todoId);

    // 선택된 항목의 슬롯 해제와 삭제를 같은 트랜잭션에서 반영한다.
    clearCurrentTodoIfSelected(todo);
    todoRepository.delete(todo);
  }

  private void clearCurrentTodoIfSelected(Todo todo) {
    Guest guest = todo.getGuest();
    if (todo.getTodoId().equals(guest.getCurrentTodoId())) {
      clearSelectedTodo(guest);
    }
  }

  private void clearSelectedTodo(Guest guest) {
    // 직접 해제와 완료·삭제에 의한 해제를 같은 방식으로 저장하고 커밋 후 통지한다.
    guest.clearCurrentTodo();
    events.publishEvent(new CurrentTaskTitleHidden(guest.getGuestId()));
  }

  private Todo findOwnedTodo(Long guestId, Long todoId) {
    // 본인 목록에서 찾을 수 없는 항목은 404로 처리한다.
    return todoRepository.findByTodoIdAndGuest_GuestId(todoId, guestId)
        .orElseThrow(() -> new ErrorException(ErrorCode.TODO_NOT_FOUND));
  }

  private void validateDailyLimit(Long guestId, LocalDate plannedDate) {
    // 현재 선택 여부와 관계없이 해당 날짜의 미완료 항목 전체를 한도에 포함한다.
    long incompleteCount =
        todoRepository.countIncompleteByGuestIdAndPlannedDate(guestId, plannedDate);
    if (incompleteCount >= MAX_INCOMPLETE_TODOS_PER_DAY) {
      throw new ErrorException(ErrorCode.TODO_DAILY_LIMIT_EXCEEDED);
    }
  }

  private boolean isInvalidReferenceTime(LocalTime referenceStartTime, LocalTime referenceEndTime) {
    return referenceStartTime == null && referenceEndTime != null;
  }

  private record TodoOrderUpdate(Long todoId, int sortOrder, Integer expectedVersion) {
  }
}
