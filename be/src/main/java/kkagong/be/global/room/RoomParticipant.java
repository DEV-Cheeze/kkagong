package kkagong.be.global.room;

import java.time.Instant;
import java.util.UUID;

public record RoomParticipant(
    UUID participationId,
    long guestId,
    long roomId,
    int seatIndex,
    Instant joinedAt
) {
}
