package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotBlank;

public record AdminGuestDeletionRequest(
    @NotBlank(message = "게스트 삭제 사유를 입력해 주세요.") String reason
) {
}
