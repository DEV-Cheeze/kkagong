package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotBlank;

public record AdminLoginRequest(
    @NotBlank(message = "운영자 로그인 ID를 입력해 주세요.")
    String loginId,
    @NotBlank(message = "비밀번호를 입력해 주세요.")
    String password
) {
}
