package kkagong.be.domain.sanction.event;

// 공동 카페 제한 커밋 후 현재 좌석과 방 구독을 정리할 게스트를 전달한다.
public record SharedRoomRestrictionApplied(long guestId) {
}
