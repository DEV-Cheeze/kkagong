package kkagong.be.domain.todo.dto.request;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

public record TodoMoveRequest(
    @NotNull(message = "이동할 계획 날짜를 입력해 주세요.")
    LocalDate plannedDate
) {
}
