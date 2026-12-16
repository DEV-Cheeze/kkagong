package kkagong.be.domain.admin.dto.response;

import java.time.Instant;
import java.util.UUID;
import kkagong.be.domain.sanction.enums.GuestSanctionType;

public record AdminGuestSanctionResponse(
    Long sanctionId,
    long guestId,
    Long reportId,
    GuestSanctionType type,
    Instant appliedAt,
    Instant expiresAt,
    UUID targetParticipationId
) {
}
