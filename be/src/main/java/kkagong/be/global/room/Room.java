package kkagong.be.global.room;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public class Room {

  private final long roomId;
  private final RoomSettings settings;

  public static Room create(long roomId, RoomSettings settings) {
    return new Room(roomId, settings);
  }
}
