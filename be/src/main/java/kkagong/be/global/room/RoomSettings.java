package kkagong.be.global.room;

public record RoomSettings(

    int maxParticipants

) {
  // 방 생성과 좌석 선택 요청은 공동 카페 배치의 좌석 수를 공유한다.
  public static final int DEFAULT_SEAT_COUNT = 18;
}
