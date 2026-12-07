package kkagong.be.domain.room.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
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
import kkagong.be.domain.room.event.CurrentTaskTitleHidden;
import kkagong.be.global.room.Room;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.room.RoomParticipant;
import kkagong.be.global.stomp.GuestStompMessageSender;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUser;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
@RequiredArgsConstructor
@Slf4j
public class RoomService {

  private final RoomManager roomManager;
  private final GuestStompMessageSender messageSender;
  private final SimpMessagingTemplate messagingTemplate;
  private final SimpUserRegistry userRegistry;
  private final Clock clock;

  public RoomInfoResponse joinRoom(long guestId) {
    // 배정 저장과 통지 발행을 같은 락으로 묶어 반납 통지와 순서가 뒤바뀌는 일을 막는다.
    synchronized (roomManager) {
      // 같은 게스트의 재요청은 기존 배정을 반환하고, 새 배정 경로에서만 입장 통지를 발행한다.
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
      roomManager.removeParticipation(guestId).ifPresent(participant -> {
        // 좌석 반납을 반영한 뒤, 남은 구독자가 지워야 할 참여 ID를 방에 전달한다.
        publishMembership(guestId, RoomMembershipResponse.solo());
        publishRoomEvent(participant.roomId(), "ROOM_MEMBER_LEFT",
            Map.of("participationId", participant.participationId()));
      });
    }
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onCurrentTaskTitleHidden(CurrentTaskTitleHidden event) {
    // 커밋 후 현재 참여를 찾아 방에 있는 게스트의 제목 제거만 발행한다.
    synchronized (roomManager) {
      roomManager.findParticipation(event.guestId()).ifPresent(participant ->
          publishRoomEvent(participant.roomId(), "ROOM_MEMBER_UPDATED",
              new RoomMemberTitleUpdate(participant.participationId(), null)));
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

    // 배정과 입장 응답 준비가 모두 성공한 뒤 기존 구독자에게 새 좌석을 알린다.
    publishMembership(guestId, membership);
    publishRoomEvent(participant.roomId(), "ROOM_MEMBER_JOINED", Map.of(
        "guestId", participant.guestId(),
        "participationId", participant.participationId(),
        "seatIndex", participant.seatIndex()));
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

  private void publishRoomEvent(long roomId, String type, Object data) {
    try {
      // 방 토픽으로 한 번 발행하고, 현재 유효한 구독자에게 브로커가 전달한다.
      messagingTemplate.convertAndSend("/topic/rooms/" + roomId,
          new RoomEvent(type, roomId, data));
    } catch (RuntimeException e) {
      // 상태 변경이 이미 확정됐으므로 통지 실패는 로그에 남긴다.
      log.warn("방 통지 발행 실패. roomId={}, type={}", roomId, type, e);
    }
  }

  private boolean isConnected(long guestId) {
    SimpUser user = userRegistry.getUser(Long.toString(guestId));
    return user != null && !user.getSessions().isEmpty();
  }

  private record RoomEvent(String type, long roomId, Object data) {
  }

  private record RoomMemberTitleUpdate(
      UUID participationId,
      // null을 명시적으로 보낸다. 클라이언트는 이 값으로 화면에 남은 제목을 지운다.
      @JsonInclude(Include.ALWAYS) String currentTaskTitle
  ) {
  }
}
