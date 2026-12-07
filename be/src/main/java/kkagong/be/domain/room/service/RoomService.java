package kkagong.be.domain.room.service;

import java.time.Clock;
import java.util.Map;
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
import org.springframework.messaging.MessagingException;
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
      Room room = roomManager.findRoomByGuestId(guestId)
          .orElseGet(() -> joinAvailableRoom(guestId));
      long roomId = room.getRoomId();
      return new RoomInfoResponse(roomId, roomManager.findParticipantsByRoomId(roomId));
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

  private Room joinAvailableRoom(long guestId) {
    Room room = roomManager.findAvailableRoom(this::isConnected)
        .orElseGet(roomManager::generateRoom);
    long roomId = room.getRoomId();
    Set<Integer> occupiedSeats = roomManager.findParticipantsByRoomId(roomId).values().stream()
        .map(RoomParticipant::seatIndex)
        .collect(Collectors.toSet());
    int[] freeSeats = IntStream.range(0, room.getSettings().maxParticipants())
        .filter(index -> !occupiedSeats.contains(index))
        .toArray();
    int seatIndex = freeSeats[ThreadLocalRandom.current().nextInt(freeSeats.length)];
    RoomParticipant participant =
        new RoomParticipant(UUID.randomUUID(), guestId, roomId, seatIndex, clock.instant());
    roomManager.addParticipation(participant);
    publishMembership(guestId, RoomMembershipResponse.from(participant));
    return room;
  }

  private void publishMembership(long guestId, RoomMembershipResponse membership) {
    try {
      messageSender.sendToGuest(Long.toString(guestId), "/queue/room-membership",
          Map.of("type", "ROOM_MEMBERSHIP_CHANGED", "data", membership));
    } catch (MessagingException e) {
      // 배정은 메모리에서 확정됐다. 통지 실패는 기록하고 나머지 응답은 완료한다.
      log.warn("방 참여 상태 통지 실패. guestId={}", guestId, e);
    }
  }

  private boolean isConnected(long guestId) {
    SimpUser user = userRegistry.getUser(Long.toString(guestId));
    return user != null && !user.getSessions().isEmpty();
  }
}
