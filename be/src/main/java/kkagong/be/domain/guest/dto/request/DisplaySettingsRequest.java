package kkagong.be.domain.guest.dto.request;

import jakarta.validation.constraints.NotNull;

public record DisplaySettingsRequest(
    @NotNull(message = "현재 할 일 공개 여부를 입력해야 합니다.")
    Boolean shareCurrentTask
) {
}
