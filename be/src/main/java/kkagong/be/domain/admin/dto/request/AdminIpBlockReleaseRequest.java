package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotBlank;

public record AdminIpBlockReleaseRequest(
    @NotBlank(message = "IP 차단 해제 사유를 입력해 주세요.")
    String reason
) {
}
