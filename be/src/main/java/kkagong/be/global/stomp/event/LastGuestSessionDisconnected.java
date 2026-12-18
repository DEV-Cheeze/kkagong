package kkagong.be.global.stomp.event;

import java.time.Instant;

public record LastGuestSessionDisconnected(long guestId, Instant disconnectedAt) {
}
