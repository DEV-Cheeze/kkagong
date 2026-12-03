package kkagong.be.domain.todo.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import kkagong.be.domain.todo.dto.response.TodoItemResponse;
import kkagong.be.domain.todo.dto.response.TodoListResponse;
import kkagong.be.domain.todo.repository.TodoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TodoQueryService {

  private static final ZoneId SEOUL_ZONE = ZoneId.of("Asia/Seoul");

  private final TodoRepository todoRepository;
  private final Clock clock;

  public TodoListResponse getTodos(Long guestId, LocalDate date) {
    // 조회 날짜를 생략하면 서버 시각을 서울 기준 날짜로 변환한다.
    LocalDate plannedDate = date == null ? LocalDate.ofInstant(clock.instant(), SEOUL_ZONE) : date;

    // 저장된 순서대로 응답을 구성한다. 대상이 없으면 빈 목록을 반환한다.
    List<TodoItemResponse> todos = todoRepository.findAllByGuestIdAndPlannedDate(guestId, plannedDate)
        .stream()
        .map(TodoItemResponse::from)
        .toList();

    return new TodoListResponse(plannedDate, todos);
  }
}
