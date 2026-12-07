package kkagong.be.domain.room.dto.response;

import java.util.Map;
import kkagong.be.global.room.RoomParticipant;

public record RoomInfoResponse(

    Long roomId,
    Map<Long, RoomParticipant> participants

) {

}
