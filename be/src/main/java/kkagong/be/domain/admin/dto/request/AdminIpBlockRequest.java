package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;

public record AdminIpBlockRequest(
    @NotBlank(message = "차단할 IP 주소를 입력해 주세요.")
    String ipAddress,
    @NotBlank(message = "IP 차단 사유를 입력해 주세요.")
    String reason,
    BigDecimal durationMinutes
) {
}
