package kkagong.be.domain.room.event;

// 현재 슬롯이 비워져 기존 공개 제목을 지워야 하는 게스트를 전달한다.
public record CurrentTaskTitleHidden(long guestId) {
}
