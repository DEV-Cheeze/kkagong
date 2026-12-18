package kkagong.be.domain.todo.dto.response;

import java.time.Instant;
import java.time.LocalTime;
import kkagong.be.domain.todo.entity.Todo;
import lombok.Builder;

@Builder
public record TodoItemResponse(
    Long todoId,
    String title,
    int sortOrder,
    LocalTime referenceStartTime,
    LocalTime referenceEndTime,
    Instant completedAt
) {

  // 화면에서 목록을 표시하는 데 사용하는 할 일 정보만 응답에 담는다.
  public static TodoItemResponse from(Todo todo) {
    return TodoItemResponse.builder()
        .todoId(todo.getTodoId())
        .title(todo.getTitle())
        .sortOrder(todo.getSortOrder())
        .referenceStartTime(todo.getReferenceStartTime())
        .referenceEndTime(todo.getReferenceEndTime())
        .completedAt(todo.getCompletedAt())
        .build();
  }
}
