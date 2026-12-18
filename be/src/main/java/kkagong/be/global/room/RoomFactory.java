package kkagong.be.global.room;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RoomFactory { //방 생성 관여

  private final RoomSettings settings;
  private final AtomicLong ROOM_SEQUENCE_NUM = new AtomicLong(0);

  private long increaseRoomId(){
    return ROOM_SEQUENCE_NUM.incrementAndGet();
  }

  public Room createRoom(){
    long roomId = increaseRoomId();

    return Room.create(roomId, settings);
  }

}
