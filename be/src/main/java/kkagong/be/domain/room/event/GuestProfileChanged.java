package kkagong.be.domain.room.event;

// 공개 프로필 값이 실제로 변경된 게스트를 커밋 이후에 방 통지 대상으로 삼는다.
public record GuestProfileChanged(long guestId) {
}
