package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotBlank;

public record AdminGuestNicknameRequest(
    @NotBlank(message = "변경할 닉네임을 입력해 주세요.")
    String nickname,
    @NotBlank(message = "닉네임 변경 사유를 입력해 주세요.")
    String reason
) {
}
