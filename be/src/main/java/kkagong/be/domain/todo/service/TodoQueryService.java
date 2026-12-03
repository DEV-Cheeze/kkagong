package kkagong.be.domain.todo.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import kkagong.be.domain.todo.dto.TodoListEntry;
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

    // 선택된 항목을 현재 슬롯에 담고 일반 목록은 조회된 순서를 유지한다.
    TodoItemResponse currentTodo = null;
    List<TodoItemResponse> todos = new ArrayList<>();
    for (TodoListEntry entry : todoRepository.findTodoListEntries(guestId, plannedDate)) {
      TodoItemResponse todo = TodoItemResponse.from(entry.todo());
      if (entry.selected()) {
        currentTodo = todo;
      } else {
        todos.add(todo);
      }
    }

    return new TodoListResponse(plannedDate, currentTodo, todos);
  }
}
