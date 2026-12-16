package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Instant;
import kkagong.be.domain.sanction.enums.GuestSanctionType;

public record AdminGuestSanctionRequest(
    @NotNull(message = "제재 유형을 선택해 주세요.") GuestSanctionType type,
    @NotBlank(message = "제재 사유를 입력해 주세요.") String reason,
    Instant expiresAt,
    @Positive(message = "신고 ID는 양수여야 합니다.") Long reportId
) {
}
