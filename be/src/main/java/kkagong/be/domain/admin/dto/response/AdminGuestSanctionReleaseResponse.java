package kkagong.be.domain.admin.dto.response;

import java.time.Instant;
import kkagong.be.domain.sanction.enums.GuestSanctionType;

public record AdminGuestSanctionReleaseResponse(
    long sanctionId,
    long guestId,
    GuestSanctionType type,
    Instant releasedAt
) {
}
