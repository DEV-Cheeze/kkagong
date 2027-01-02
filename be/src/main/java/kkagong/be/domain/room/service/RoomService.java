package kkagong.be.domain.room.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import kkagong.be.domain.guest.enums.DrinkType;
import kkagong.be.domain.room.dto.response.RoomInfoResponse;
import kkagong.be.domain.room.dto.response.RoomMembershipResponse;
import kkagong.be.domain.room.dto.response.RoomStateResponse.PublicTimer;
import kkagong.be.domain.room.event.CurrentTaskTitleHidden;
import kkagong.be.domain.room.event.GuestProfileChanged;
import kkagong.be.domain.room.event.GuestTaskSharingChanged;
import kkagong.be.domain.room.repository.RoomStateRepository;
import kkagong.be.domain.room.repository.RoomStateRepository.TaskSharing;
import kkagong.be.domain.sanction.event.RoomKickApplied;
import kkagong.be.domain.sanction.event.SharedRoomRestrictionApplied;
import kkagong.be.domain.sanction.service.GuestRestrictionService;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.room.Room;
import kkagong.be.global.room.RoomCoffee;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.room.RoomParticipant;
import kkagong.be.global.room.RoomParticipant.TableProp;
import kkagong.be.global.stomp.GuestStompMessageSender;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import kkagong.be.global.stomp.RoomSubscriptionInterceptor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
@RequiredArgsConstructor
@Slf4j
public class RoomService {

  private static final String MEMBER_UPDATED = "ROOM_MEMBER_UPDATED";
  private static final Duration CHEER_NOTE_COOLDOWN = Duration.ofSeconds(30);

  private final RoomManager roomManager;
  private final RoomStateRepository roomStateRepository;
  private final GuestStompMessageSender messageSender;
  private final SimpMessagingTemplate messagingTemplate;
  private final GuestStompSessionRegistry sessions;
  private final RoomSubscriptionInterceptor roomSubscriptions;
  private final GuestRestrictionService restrictions;
  private final Clock clock;
  private final Cache<Long, Instant> nextCheerNoteAt = Caffeine.newBuilder()
      .expireAfterWrite(CHEER_NOTE_COOLDOWN).build();

  public RoomInfoResponse joinRoom(long guestId) {
    synchronized (restrictions.lockFor(guestId)) {
      // 커밋 후 반납과 순서를 맞추되, 제한 조회 중에는 방 전체 락을 잡지 않는다.
      if (restrictions.isFullServiceRestricted(guestId)) {
        throw new ErrorException(ErrorCode.FULL_SERVICE_RESTRICTED);
      }
      if (restrictions.isSharedRoomRestricted(guestId)) {
        throw new ErrorException(ErrorCode.SHARED_ROOM_RESTRICTED);
      }
      // 배정 저장과 통지 발행을 같은 락으로 묶어 반납 통지와 순서가 뒤바뀌는 일을 막는다.
      synchronized (roomManager) {
        // 폐기 전에 처리 큐에 들어온 입장 요청도 좌석 반납을 지나 다시 배정할 수 없다.
        if (sessions.isCurrentSessionRevoked()) {
          throw new ErrorException(ErrorCode.UNAUTHORIZED);
        }
        // 같은 게스트의 재요청은 기존 배정을 반환하고, 새 배정 경로에서만 입장 통지를 발행한다.
        return roomManager.findRoomByGuestId(guestId)
            .map(this::getRoomInfo)
            .orElseGet(() -> joinAvailableRoom(guestId));
      }
    }
  }

  public RoomMembershipResponse getMembership(long guestId) {
    // 응답이 유실돼 다시 조회해도 현재 배정만 확인한다.
    return roomManager.findParticipation(guestId)
        .map(RoomMembershipResponse::from)
        .orElseGet(RoomMembershipResponse::solo);
  }

  public RoomMembershipResponse selectSeat(long guestId, UUID participationId, int seatIndex) {
    synchronized (restrictions.lockFor(guestId)) {
      if (restrictions.isFullServiceRestricted(guestId)) {
        throw new ErrorException(ErrorCode.FULL_SERVICE_RESTRICTED);
      }
      if (restrictions.isSharedRoomRestricted(guestId)) {
        throw new ErrorException(ErrorCode.SHARED_ROOM_RESTRICTED);
      }
      synchronized (roomManager) {
        RoomParticipant current = roomManager.findParticipation(guestId)
            .orElseThrow(() -> new ErrorException(ErrorCode.ROOM_PARTICIPATION_CHANGED));
        RoomParticipant moved = roomManager.moveSeat(guestId, participationId, seatIndex);
        RoomMembershipResponse membership = RoomMembershipResponse.from(moved);
        if (current.seatIndex() != moved.seatIndex()) {
          publishMembership(guestId, membership);
          publishRoomEvent(roomManager.requireRoom(moved.roomId()), MEMBER_UPDATED,
              Map.of("participationId", moved.participationId(), "seatIndex", moved.seatIndex(),
                  "tableProp", moved.tableProp()));
        }
        return membership;
      }
    }
  }

  public void updateTableProp(long guestId, UUID participationId, long expectedRevision,
      TableProp tableProp) {
    synchronized (restrictions.lockFor(guestId)) {
      if (restrictions.isFullServiceRestricted(guestId)) {
        throw new ErrorException(ErrorCode.FULL_SERVICE_RESTRICTED);
      }
      if (restrictions.isSharedRoomRestricted(guestId)) {
        throw new ErrorException(ErrorCode.SHARED_ROOM_RESTRICTED);
      }
      synchronized (roomManager) {
        roomManager.updateTableProp(guestId, participationId, expectedRevision, tableProp)
            .ifPresent(updated -> publishRoomEvent(roomManager.requireRoom(updated.roomId()),
                MEMBER_UPDATED, Map.of("participationId", updated.participationId(),
                    "tableProp", updated.tableProp())));
      }
    }
  }

  public void updateCoffee(long guestId, UUID participationId, long remainingMs, long drainingMs) {
    synchronized (restrictions.lockFor(guestId)) {
      if (restrictions.isFullServiceRestricted(guestId)) {
        throw new ErrorException(ErrorCode.FULL_SERVICE_RESTRICTED);
      }
      if (restrictions.isSharedRoomRestricted(guestId)) {
        throw new ErrorException(ErrorCode.SHARED_ROOM_RESTRICTED);
      }
      synchronized (roomManager) {
        Instant now = clock.instant();
        RoomCoffee coffee = new RoomCoffee(remainingMs, now, now.plusMillis(Math.min(remainingMs, drainingMs)));
        RoomParticipant participant = roomManager.updateCoffee(guestId, participationId, coffee);
        publishRoomEvent(roomManager.requireRoom(participant.roomId()), MEMBER_UPDATED,
            Map.of("participationId", participationId, "coffee", coffee.snapshot(now)));
      }
    }
  }

  public void announceCoffeeOrder(long guestId, UUID participationId, DrinkType drinkType) {
    var profile = roomStateRepository.findPublicProfile(guestId)
        .orElseThrow(() -> new ErrorException(ErrorCode.GUEST_NOT_FOUND));
    synchronized (roomManager) {
      RoomParticipant participant = roomManager.findParticipation(guestId)
          .filter(current -> current.participationId().equals(participationId))
          .orElseThrow(() -> new ErrorException(ErrorCode.ROOM_PARTICIPATION_CHANGED));
      long roomId = participant.roomId();
      messagingTemplate.convertAndSend("/topic/rooms/" + roomId, (Object) Map.of(
          "type", "CAFE_COFFEE_ORDERED", "roomId", roomId,
          "data", Map.of("participationId", participationId, "nickname", profile.nickname(),
              "drinkType", drinkType)));
    }
  }

  public void sendCheerNote(long guestId, UUID participationId, UUID recipientId,
      String messageId, String paperId) {
    if (participationId.equals(recipientId)) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    var profile = roomStateRepository.findPublicProfile(guestId)
        .orElseThrow(() -> new ErrorException(ErrorCode.GUEST_NOT_FOUND));
    synchronized (roomManager) {
      RoomParticipant sender = roomManager.findParticipation(guestId)
          .filter(current -> current.participationId().equals(participationId))
          .orElseThrow(() -> new ErrorException(ErrorCode.ROOM_PARTICIPATION_CHANGED));
      Instant sentAt = clock.instant();
      RoomParticipant recipient = roomManager.findParticipantsByRoomId(sender.roomId()).values()
          .stream()
          .filter(member -> member.participationId().equals(recipientId)
              && sessions.isGuestConnected(member.guestId(), sentAt))
          .findFirst()
          .orElseThrow(() -> new ErrorException(ErrorCode.ROOM_PARTICIPATION_CHANGED));
      Instant availableAt = nextCheerNoteAt.getIfPresent(guestId);
      if (availableAt != null && sentAt.isBefore(availableAt)) {
        throw new ErrorException(ErrorCode.CHEER_NOTE_COOLDOWN);
      }
      messageSender.sendToGuest(Long.toString(recipient.guestId()), "/queue/cheer-notes", Map.of(
          "type", "CAFE_CHEER_NOTE", "data", Map.of(
              "id", UUID.randomUUID(), "sender", profile.nickname(), "sentAt", sentAt.toString(),
              "recipientId", recipientId, "messageId", messageId, "paperId", paperId)));
      nextCheerNoteAt.put(guestId, sentAt.plus(CHEER_NOTE_COOLDOWN));
    }
  }

  public void leaveRoom(long guestId) {
    synchronized (roomManager) {
      // 마지막 좌석을 반납하면 방이 제거되므로 반납 전에 방 참조를 확보한다.
      roomManager.findRoomByGuestId(guestId).ifPresent(room ->
          roomManager.removeParticipation(guestId).ifPresent(participant -> {
            // 반납을 반영한 뒤 남은 구독자에게 지워야 할 참여 ID를 보낸다.
            publishMembership(guestId, RoomMembershipResponse.solo());
            publishRoomEvent(room, "ROOM_MEMBER_LEFT",
                Map.of("participationId", participant.participationId()));
          }));
    }
  }

  public void releaseExpiredSeat(long guestId, UUID participationId) {
    synchronized (roomManager) {
      // 이전 배정의 유예 작업은 이미 반납했거나 새로 배정된 좌석에 영향을 주지 않는다.
      roomManager.findParticipation(guestId)
          .filter(participant -> participationId.equals(participant.participationId()))
          .ifPresent(participant -> leaveRoom(guestId));
    }
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onRoomKickApplied(RoomKickApplied event) {
    synchronized (roomManager) {
      // 방 락 안에서 참여 ID를 비교해 조치 시점과 동일한 좌석만 반납한다.
      roomManager.findParticipation(event.guestId())
          .filter(participant -> event.participationId().equals(participant.participationId()))
          .ifPresent(this::leaveRoomAndRemoveSubscriptions);
    }
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onSharedRoomRestrictionApplied(SharedRoomRestrictionApplied event) {
    long guestId = event.guestId();
    synchronized (restrictions.lockFor(guestId)) {
      // 처리가 지연됐다면 제한이 여전히 유효한지 확인하고, 만료·해제 뒤의 배정을 보호한다.
      if (restrictions.isSharedRoomRestricted(guestId)) {
        removeCurrentRoomAccess(guestId);
      }
    }
  }

  public void removeCurrentRoomAccess(long guestId) {
    synchronized (roomManager) {
      roomManager.findParticipation(guestId).ifPresent(this::leaveRoomAndRemoveSubscriptions);
    }
  }

  private void leaveRoomAndRemoveSubscriptions(RoomParticipant participant) {
    // 기존 좌석 반납과 개인 모드 통지를 호출하고, 해당 참여의 방 구독을 정리한다.
    leaveRoom(participant.guestId());
    roomSubscriptions.removeParticipationSubscriptions(participant);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onCurrentTaskTitleHidden(CurrentTaskTitleHidden event) {
    // 커밋 결과를 반영해 기존에 표시한 공개 제목을 지운다.
    publishMemberUpdate(event.guestId(),
        participationId -> new RoomMemberTitleUpdate(participationId, null));
  }

  public void publishTimerUpdate(long guestId, TimerState state, Instant serverNow) {
    // 저장이 끝난 타이머의 공개 필드만 방 화면에 보낸다.
    publishMemberUpdate(guestId,
        participationId -> Map.of("participationId", participationId,
            "timer", PublicTimer.from(state, serverNow)));
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onGuestProfileChanged(GuestProfileChanged event) {
    roomManager.findParticipation(event.guestId()).ifPresent(participant ->
        publishCommittedMemberUpdate(participant,
            () -> roomStateRepository.findPublicProfile(participant.guestId())
                .map(profile -> Map.of("participationId", participant.participationId(),
                    "profile", profile))));
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onGuestTaskSharingChanged(GuestTaskSharingChanged event) {
    roomManager.findParticipation(event.guestId()).ifPresent(participant ->
        publishCommittedMemberUpdate(participant,
            () -> roomStateRepository.findTaskSharing(participant.guestId())
                .map(sharing -> taskSharingUpdate(participant.participationId(), sharing))));
  }

  private Map<String, Object> taskSharingUpdate(UUID participationId, TaskSharing sharing) {
    Map<String, Object> data = new HashMap<>();
    data.put("participationId", participationId);
    data.put("shareCurrentTask", sharing.getShareCurrentTask());
    data.put("shareTodayTasks", sharing.getShareTodayTasks());
    if (!sharing.getShareCurrentTask()) {
      // 이전에 수신한 공개 제목은 지운다. 공개된 항목은 공책 API에서 조회한다.
      data.put("currentTaskTitle", null);
    }
    return data;
  }

  private void publishCommittedMemberUpdate(RoomParticipant participant,
      Supplier<Optional<?>> readData) {
    // 같은 참여의 조회와 발행을 직렬화하고 커밋된 최신 값을 DTO로 읽는다.
    synchronized (restrictions.lockFor(participant.guestId())) {
      readData.get().ifPresent(data -> {
        // DB 조회는 방 락 밖에서 끝낸다. 발행 전에 조회를 시작할 때의 참여가 유효한지 확인한다.
        synchronized (roomManager) {
          if (roomManager.findParticipation(participant.guestId())
              .filter(participant::sameParticipation).isPresent()) {
            publishRoomEvent(roomManager.requireRoom(participant.roomId()), MEMBER_UPDATED, data);
          }
        }
      });
    }
  }

  private void publishMemberUpdate(long guestId, Function<UUID, Object> eventData) {
    // 현재 참여 확인과 발행을 같은 락 안에서 처리해 입·퇴장과의 순서를 지킨다.
    synchronized (roomManager) {
      roomManager.findParticipation(guestId).ifPresent(participant ->
          publishRoomEvent(roomManager.requireRoom(participant.roomId()), MEMBER_UPDATED,
              eventData.apply(participant.participationId())));
    }
  }

  private RoomInfoResponse joinAvailableRoom(long guestId) {
    // 유예 좌석은 점유로 남기고, 우선순위의 접속자 수는 유효한 소켓이 있는 게스트만 센다.
    Instant now = clock.instant();
    Optional<Room> availableRoom = roomManager.findAvailableRoom(
        seatedGuestId -> sessions.hasActiveSession(seatedGuestId, now));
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
    publishRoomEvent(room, "ROOM_MEMBER_JOINED", Map.of(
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

  private void publishRoomEvent(Room room, String type, Object data) {
    // 방 락 안에서 확정된 변경에만 새 순번을 부여하고 같은 순서로 브로커에 넘긴다.
    long roomId = room.getRoomId();
    long revision = roomManager.advanceRevision(room);
    try {
      // 방 토픽으로 한 번 발행하고, 현재 유효한 구독자에게 브로커가 전달한다.
      messagingTemplate.convertAndSend("/topic/rooms/" + roomId,
          new RoomEvent(type, roomId, revision, data));
    } catch (RuntimeException e) {
      // 상태 변경이 이미 확정됐으므로 통지 실패는 로그에 남긴다.
      log.warn("방 통지 발행 실패. roomId={}, type={}", roomId, type, e);
    }
  }

  private record RoomEvent(String type, long roomId, long revision, Object data) {
  }

  private record RoomMemberTitleUpdate(
      UUID participationId,
      // null을 명시적으로 보낸다. 클라이언트는 이 값으로 화면에 남은 제목을 지운다.
      @JsonInclude(Include.ALWAYS) String currentTaskTitle
  ) {
  }
}
