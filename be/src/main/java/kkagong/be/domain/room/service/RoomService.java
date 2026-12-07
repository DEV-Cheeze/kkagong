package kkagong.be.domain.room.service;

import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import kkagong.be.domain.room.dto.response.RoomInfoResponse;
import kkagong.be.domain.room.dto.response.RoomMembershipResponse;
import kkagong.be.global.room.Room;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.room.RoomParticipant;
import kkagong.be.global.stomp.GuestStompMessageSender;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.user.SimpUser;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class RoomService {

  private final RoomManager roomManager;
  private final GuestStompMessageSender messageSender;
  private final SimpUserRegistry userRegistry;
  private final Clock clock;

  public RoomInfoResponse joinRoom(long guestId) {
    // 배정 저장과 통지 발행을 같은 락으로 묶어 반납 통지와 순서가 뒤바뀌는 일을 막는다.
    synchronized (roomManager) {
      return roomManager.findRoomByGuestId(guestId)
          .map(this::getRoomInfo)
          .orElseGet(() -> joinAvailableRoom(guestId));
    }
  }

  public RoomMembershipResponse getMembership(long guestId) {
    // 응답이 유실돼 다시 조회해도 현재 배정만 확인한다.
    return roomManager.findParticipation(guestId)
        .map(RoomMembershipResponse::from)
        .orElseGet(RoomMembershipResponse::solo);
  }

  public void leaveRoom(long guestId) {
    synchronized (roomManager) {
      if (roomManager.removeParticipation(guestId)) {
        publishMembership(guestId, RoomMembershipResponse.solo());
      }
    }
  }

  private RoomInfoResponse joinAvailableRoom(long guestId) {
    Optional<Room> availableRoom = roomManager.findAvailableRoom(this::isConnected);
    Room room = availableRoom.orElseGet(roomManager::generateRoom);
    RoomParticipant participant = null;
    RoomInfoResponse response;
    RoomMembershipResponse membership;
    try {
      participant = createParticipation(guestId, room);
      membership = RoomMembershipResponse.from(participant);
      roomManager.addParticipation(participant);
      response = getRoomInfo(room);
    } catch (RuntimeException e) {
      // 아직 통지하지 않은 배정과 이번 요청에서 만든 빈 방만 되돌린다.
      roomManager.rollbackAssignment(room.getRoomId(), participant, availableRoom.isEmpty());
      throw e;
    }

    publishMembership(guestId, membership);
    return response;
  }

  private RoomInfoResponse getRoomInfo(Room room) {
    long roomId = room.getRoomId();
    return new RoomInfoResponse(roomId, roomManager.findParticipantsByRoomId(roomId));
  }

  private RoomParticipant createParticipation(long guestId, Room room) {
    long roomId = room.getRoomId();
    Set<Integer> occupiedSeats = roomManager.findParticipantsByRoomId(roomId).values().stream()
        .map(RoomParticipant::seatIndex)
        .collect(Collectors.toSet());
    int[] freeSeats = IntStream.range(0, room.getSettings().maxParticipants())
        .filter(index -> !occupiedSeats.contains(index))
        .toArray();
    int seatIndex = freeSeats[ThreadLocalRandom.current().nextInt(freeSeats.length)];
    return new RoomParticipant(UUID.randomUUID(), guestId, roomId, seatIndex, clock.instant());
  }

  private void publishMembership(long guestId, RoomMembershipResponse membership) {
    try {
      messageSender.sendToGuest(Long.toString(guestId), "/queue/room-membership",
          Map.of("type", "ROOM_MEMBERSHIP_CHANGED", "data", membership));
    } catch (RuntimeException e) {
      // 배정은 메모리에서 확정됐다. 통지 실패는 기록하고 나머지 응답은 완료한다.
      log.warn("방 참여 상태 통지 실패. guestId={}", guestId, e);
    }
  }

  private boolean isConnected(long guestId) {
    SimpUser user = userRegistry.getUser(Long.toString(guestId));
    return user != null && !user.getSessions().isEmpty();
  }
}
