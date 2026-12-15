package kkagong.be.domain.guest.dto.response;

import java.time.Instant;

public record GuestIpBlockResponse(String reasonCode, Instant expiresAt) {
}
