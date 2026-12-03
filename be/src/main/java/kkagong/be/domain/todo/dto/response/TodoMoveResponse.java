package kkagong.be.domain.todo.dto.response;

import java.time.LocalDate;

// 이동한 할 일의 ID와 저장된 계획 날짜를 반환한다.
public record TodoMoveResponse(Long todoId, LocalDate plannedDate) {
}
