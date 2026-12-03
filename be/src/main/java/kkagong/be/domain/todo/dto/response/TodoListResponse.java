package kkagong.be.domain.todo.dto.response;

import java.time.LocalDate;
import java.util.List;

// 날짜를 생략한 요청에서도 실제로 조회한 날짜를 목록과 함께 반환한다.
public record TodoListResponse(
    LocalDate date,
    List<TodoItemResponse> todos
) {
}
