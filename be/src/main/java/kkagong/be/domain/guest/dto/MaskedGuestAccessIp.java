package kkagong.be.domain.guest.dto;

import java.time.Instant;

public record MaskedGuestAccessIp(String maskedIp, Instant collectedAt) {
}
