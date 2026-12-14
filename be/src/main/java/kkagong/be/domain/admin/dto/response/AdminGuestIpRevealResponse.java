package kkagong.be.domain.admin.dto.response;

import java.time.Instant;

public record AdminGuestIpRevealResponse(Long guestId, String ipAddress, Instant collectedAt) {
}
