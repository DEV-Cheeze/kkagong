package kkagong.be.domain.room.event;

// 공개 설정 변경 또는 현재 슬롯 해제로 기존 공개 제목을 지워야 하는 게스트를 전달한다.
public record CurrentTaskTitleHidden(long guestId) {
}
