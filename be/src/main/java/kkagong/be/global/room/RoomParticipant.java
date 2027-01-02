package kkagong.be.global.room;

import java.time.Instant;
import java.util.UUID;

public record RoomParticipant(
    UUID participationId,
    long guestId,
    long roomId,
    int seatIndex,
    Instant joinedAt,
    TableProp tableProp,
    RoomCoffee coffee
) {
  public RoomParticipant(UUID participationId, long guestId, long roomId, int seatIndex,
      Instant joinedAt) {
    this(participationId, guestId, roomId, seatIndex, joinedAt, TableProp.NONE);
  }

  public RoomParticipant(UUID participationId, long guestId, long roomId, int seatIndex,
      Instant joinedAt, TableProp tableProp) {
    this(participationId, guestId, roomId, seatIndex, joinedAt, tableProp, null);
  }

  public enum TableProp {
    NONE, LAPTOP_BLACK, LAPTOP_WHITE, LAPTOP_GOLD, TABLET_BLACK, TABLET_WHITE, WORKBOOK, NOTEBOOK, LAPTOP_SILVER, TABLET_SILVER, TABLET_ROSE_GOLD,
    LEGAL_PAD, BOOK_RED, BOOK_YELLOW, BOOK_GREEN, BOOK_BLUE
  }

  public boolean sameParticipation(RoomParticipant other) {
    return other != null && guestId == other.guestId && roomId == other.roomId
        && participationId.equals(other.participationId);
  }
}
