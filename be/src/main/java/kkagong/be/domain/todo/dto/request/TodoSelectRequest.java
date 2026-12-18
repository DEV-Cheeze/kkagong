package kkagong.be.domain.todo.dto.request;

import jakarta.validation.constraints.NotNull;

public record TodoSelectRequest(
    @NotNull(message = "선택할 할 일 ID를 입력해 주세요.")
    Long todoId
) {
}
