package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;

public record AdminGuestRetentionRequest(
    @NotNull(message = "새 보관 만료 시각을 입력해 주세요.")
    LocalDateTime expiresAt,
    @NotBlank(message = "보관 기한 연장 사유를 입력해 주세요.")
    String reason
) {
}
