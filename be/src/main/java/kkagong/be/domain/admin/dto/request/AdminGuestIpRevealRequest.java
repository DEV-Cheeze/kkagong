package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotBlank;

public record AdminGuestIpRevealRequest(
    @NotBlank(message = "원본 IP 열람 사유를 입력해 주세요.")
    String reason
) {
}
