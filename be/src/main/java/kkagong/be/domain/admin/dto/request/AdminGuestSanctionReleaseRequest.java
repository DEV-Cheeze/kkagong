package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotBlank;

public record AdminGuestSanctionReleaseRequest(
    @NotBlank(message = "제재 해제 사유를 입력해 주세요.") String reason
) {
}
