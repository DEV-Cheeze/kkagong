package kkagong.be.domain.todo.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

public record TodoCreateRequest(
    @NotNull(message = "할 일 생성 요청 키를 입력해 주세요.")
    UUID createRequestId,
    @NotBlank(message = "할 일 제목을 입력해 주세요.")
    @Size(max = 60, message = "할 일 제목은 60자 이하여야 합니다.")
    String title,
    LocalDate plannedDate,
    LocalTime referenceStartTime,
    LocalTime referenceEndTime
) {

  public TodoCreateRequest {
    // 앞뒤 공백을 제거한 제목을 검증하고 저장한다.
    if (title != null) {
      title = title.strip();
    }
  }
}
