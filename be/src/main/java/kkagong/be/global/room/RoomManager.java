package kkagong.be.global.room;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.LongPredicate;
import java.util.stream.Collectors;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.room.RoomParticipant.TableProp;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RoomManager {

  private static final int MAX_OCCUPIED_SEATS = 1_000;
  private static final int MAX_ROOMS = 50;

  private final RoomFactory roomFactory;
  private final Map<Long, Room> roomsById = new HashMap<>();
  // 게스트 ID로 참여 정보와 배정된 방을 찾는다.
  private final Map<Long, RoomParticipant> participantsByGuestId = new HashMap<>();

  public synchronized int activeRoomCount() {
    return roomsById.size();
  }

  public synchronized int occupiedSeatCount() {
    return participantsByGuestId.size();
  }

  public synchronized Optional<RoomParticipant> findParticipation(long guestId) {
    return Optional.ofNullable(participantsByGuestId.get(guestId));
  }

  public synchronized Optional<Room> findRoomByGuestId(long guestId) {
    return findParticipation(guestId).map(participant -> roomsById.get(participant.roomId()));
  }

  public synchronized Room requireRoom(long roomId) {
    return Optional.ofNullable(roomsById.get(roomId))
        .orElseThrow(() -> new ErrorException(ErrorCode.ROOM_ACCESS_DENIED));
  }

  public synchronized long advanceRevision(Room room) {
    // 마지막 퇴장으로 맵에서 제거된 방도 반납 전 참조로 마지막 순번을 발급한다.
    return room.advanceRevision();
  }

  public synchronized Room generateRoom() {
    if (roomsById.size() >= MAX_ROOMS) {
      throw new ErrorException(ErrorCode.ROOM_CAPACITY_REACHED);
    }
    checkOccupancyLimit();
    Room room = roomFactory.createRoom();
    roomsById.put(room.getRoomId(), room);
    return room;
  }

  public synchronized void addParticipation(RoomParticipant participant) {
    Room room = roomsById.get(participant.roomId());
    if (room == null || participant.seatIndex() < 0
        || participant.seatIndex() >= room.getSettings().maxParticipants()) {
      throw new IllegalArgumentException("존재하는 방의 좌석을 지정해야 합니다.");
    }
    if (participantsByGuestId.containsKey(participant.guestId())) {
      throw new IllegalStateException("이미 좌석을 배정받은 게스트입니다.");
    }
    if (isSeatOccupied(participant.roomId(), participant.seatIndex())) {
      throw new IllegalStateException("이미 배정된 좌석입니다.");
    }

    checkOccupancyLimit();
    participantsByGuestId.put(participant.guestId(), participant);
  }

  public synchronized RoomParticipant moveSeat(long guestId, UUID participationId,
      int seatIndex) {
    RoomParticipant current = findParticipation(guestId)
        .filter(seated -> participationId.equals(seated.participationId()))
        .orElseThrow(() -> new ErrorException(ErrorCode.ROOM_PARTICIPATION_CHANGED));
    Room room = requireRoom(current.roomId());
    if (seatIndex < 0 || seatIndex >= room.getSettings().maxParticipants()) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    if (current.seatIndex() == seatIndex) {
      return current;
    }
    if (isSeatOccupied(current.roomId(), seatIndex)) {
      throw new ErrorException(ErrorCode.ROOM_SEAT_OCCUPIED);
    }

    // 빈자리 확인과 배정 교체를 하나의 락에서 완료해 이동 전 자리를 바로 비운다.
    RoomParticipant moved = new RoomParticipant(current.participationId(), current.guestId(),
        current.roomId(), seatIndex, current.joinedAt(), TableProp.NONE, current.coffee());
    participantsByGuestId.put(current.guestId(), moved);
    return moved;
  }

  public synchronized Optional<RoomParticipant> updateTableProp(long guestId, UUID participationId,
      long expectedRevision, TableProp tableProp) {
    RoomParticipant current = findParticipation(guestId)
        .filter(seated -> participationId.equals(seated.participationId()))
        .orElseThrow(() -> new ErrorException(ErrorCode.ROOM_PARTICIPATION_CHANGED));
    if (current.tableProp() == tableProp) {
      return Optional.empty();
    }
    // Placement uses the same room state that the client used to check for overlaps.
    if (tableProp != TableProp.NONE && requireRoom(current.roomId()).getRevision() != expectedRevision) {
      throw new ErrorException(ErrorCode.ROOM_STATE_CHANGED);
    }
    RoomParticipant updated = new RoomParticipant(current.participationId(), current.guestId(),
        current.roomId(), current.seatIndex(), current.joinedAt(), tableProp, current.coffee());
    participantsByGuestId.put(guestId, updated);
    return Optional.of(updated);
  }

  public synchronized RoomParticipant updateCoffee(long guestId, UUID participationId,
      RoomCoffee coffee) {
    RoomParticipant current = findParticipation(guestId)
        .filter(seated -> participationId.equals(seated.participationId()))
        .orElseThrow(() -> new ErrorException(ErrorCode.ROOM_PARTICIPATION_CHANGED));
    RoomParticipant updated = new RoomParticipant(current.participationId(), current.guestId(),
        current.roomId(), current.seatIndex(), current.joinedAt(), current.tableProp(), coffee);
    participantsByGuestId.put(guestId, updated);
    return updated;
  }

  private boolean isSeatOccupied(long roomId, int seatIndex) {
    return participantsByGuestId.values().stream()
        .anyMatch(current -> current.roomId() == roomId && current.seatIndex() == seatIndex);
  }

  public synchronized Optional<RoomParticipant> removeParticipation(long guestId) {
    RoomParticipant participant = participantsByGuestId.remove(guestId);
    if (participant == null) {
      return Optional.empty();
    }

    // 좌석을 반납한 뒤 마지막 점유가 사라진 방을 같은 락에서 정리한다.
    removeRoomIfEmpty(participant.roomId());
    // 반납된 참여를 반환해 퇴장 통지에서 방과 참여 ID를 사용할 수 있게 한다.
    return Optional.of(participant);
  }

  public synchronized void rollbackAssignment(long roomId, RoomParticipant participant,
      boolean roomCreated) {
    if (participant != null) {
      participantsByGuestId.remove(participant.guestId(), participant);
    }
    if (roomCreated) {
      removeRoomIfEmpty(roomId);
    }
  }

  private void removeRoomIfEmpty(long roomId) {
    boolean roomOccupied = participantsByGuestId.values().stream()
        .anyMatch(remaining -> remaining.roomId() == roomId);
    if (!roomOccupied) {
      roomsById.remove(roomId);
    }
  }

  public synchronized Optional<Room> findAvailableRoom(LongPredicate isConnected) {
    Map<Long, Integer> occupiedByRoom = new HashMap<>();
    Map<Long, Integer> connectedByRoom = new HashMap<>();

    // 좌석 점유는 빈자리 판정에, 연결된 게스트 수는 방 우선순위에 쓴다.
    for (RoomParticipant participant : participantsByGuestId.values()) {
      long roomId = participant.roomId();
      occupiedByRoom.merge(roomId, 1, Integer::sum);
      if (isConnected.test(participant.guestId())) {
        connectedByRoom.merge(roomId, 1, Integer::sum);
      }
    }

    Comparator<Room> priority = Comparator
        .comparingInt((Room room) -> connectedByRoom.getOrDefault(room.getRoomId(), 0))
        .reversed()
        .thenComparingLong(Room::getRoomId);

    return roomsById.values().stream()
        .filter(room -> occupiedByRoom.getOrDefault(room.getRoomId(), 0)
            < room.getSettings().maxParticipants())
        .min(priority);
  }

  public synchronized Map<Long, RoomParticipant> findParticipantsByRoomId(long roomId) {
    return participantsByGuestId.values().stream()
        .filter(participant -> participant.roomId() == roomId)
        .collect(Collectors.toUnmodifiableMap(RoomParticipant::guestId, Function.identity()));
  }

  private void checkOccupancyLimit() {
    if (participantsByGuestId.size() >= MAX_OCCUPIED_SEATS) {
      throw new ErrorException(ErrorCode.ROOM_CAPACITY_REACHED);
    }
  }
}
