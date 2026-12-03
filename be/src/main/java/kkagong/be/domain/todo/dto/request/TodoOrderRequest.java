package kkagong.be.domain.todo.dto.request;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;

public record TodoOrderRequest(

    @NotNull(message = "계획 날짜를 입력해 주세요.")
    LocalDate plannedDate,
    @NotNull(message = "계획을 선택해주세요.")
    List<Long> todoIds

) {

}
