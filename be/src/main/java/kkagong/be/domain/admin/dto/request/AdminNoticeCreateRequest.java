package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotBlank;

public record AdminNoticeCreateRequest(
    @NotBlank(message = "공지 제목을 입력해 주세요.") String title,
    @NotBlank(message = "공지 본문을 입력해 주세요.") String body
) {
}
