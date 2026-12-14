package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotBlank;

public record AdminGuestNicknameResetRequest(
    @NotBlank(message = "닉네임 초기화 사유를 입력해 주세요.")
    String reason
) {
}
