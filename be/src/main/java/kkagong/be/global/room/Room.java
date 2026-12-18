package kkagong.be.global.room;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public class Room {

  private final long roomId;
  private final RoomSettings settings;
  // 방 공개 상태의 변경 순번은 RoomManager 락 안에서 읽고 갱신한다.
  private long revision;

  public static Room create(long roomId, RoomSettings settings) {
    return new Room(roomId, settings);
  }

  long advanceRevision() {
    return ++revision;
  }
}
