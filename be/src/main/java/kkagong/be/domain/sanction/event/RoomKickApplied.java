package kkagong.be.domain.sanction.event;

import java.util.UUID;

// 커밋 후 반납할 좌석을 조치에 저장된 참여 ID로 식별한다.
public record RoomKickApplied(long guestId, UUID participationId) {
}
