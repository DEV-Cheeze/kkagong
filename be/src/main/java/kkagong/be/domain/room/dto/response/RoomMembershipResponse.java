package kkagong.be.domain.room.dto.response;

import java.util.UUID;
import kkagong.be.global.room.RoomParticipant;

public record RoomMembershipResponse(
    Mode mode,
    Assignment assignment
) {

  public static RoomMembershipResponse from(RoomParticipant participant) {
    Assignment assignment =
        new Assignment(participant.roomId(), participant.participationId(), participant.seatIndex());
    return new RoomMembershipResponse(Mode.SHARED, assignment);
  }

  public static RoomMembershipResponse solo() {
    return new RoomMembershipResponse(Mode.SOLO, null);
  }

  public enum Mode {
    SOLO,
    SHARED
  }

  public record Assignment(long roomId, UUID participationId, int seatIndex) {
  }
}
