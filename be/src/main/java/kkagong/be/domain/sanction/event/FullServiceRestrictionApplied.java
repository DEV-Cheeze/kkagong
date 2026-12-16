package kkagong.be.domain.sanction.event;

import java.time.Instant;

public record FullServiceRestrictionApplied(long guestId, Instant expiresAt) {
}
