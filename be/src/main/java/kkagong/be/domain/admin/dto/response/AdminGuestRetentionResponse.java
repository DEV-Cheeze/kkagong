package kkagong.be.domain.admin.dto.response;

import java.time.LocalDateTime;

public record AdminGuestRetentionResponse(Long guestId, LocalDateTime expiresAt) {
}
