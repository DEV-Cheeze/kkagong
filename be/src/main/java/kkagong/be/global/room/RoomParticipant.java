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

  public boolean sameParticipation(RoomParticipant other) {
    return other != null && guestId == other.guestId && roomId == other.roomId
        && participationId.equals(other.participationId);
  }
}
