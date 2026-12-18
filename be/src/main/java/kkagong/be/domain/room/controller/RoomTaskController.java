package kkagong.be.domain.room.controller;

import kkagong.be.domain.guest.service.GuestSessionRecoveryService;
import kkagong.be.domain.room.dto.TaskMessage;
import kkagong.be.domain.room.dto.response.RoomInfoResponse;
import kkagong.be.domain.room.service.RoomService;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;

@Controller
@RequiredArgsConstructor
@Slf4j
public class RoomTaskController {

  private final SimpMessagingTemplate messagingTemplate;
  private final RoomService roomService;
  private final GuestSessionRecoveryService recoveryService;


  @MessageMapping("/rooms/{roomId}/tasks")
  public void sendTask(
      @DestinationVariable("roomId") long roomId,
      @Payload TaskMessage message
  ) {
    log.info("메시지 수신: roomId={}, sender={}, task={}",
        roomId, message.sender(), message.task());

    // 해당 토픽을 구독한 세션들에게 전달
    messagingTemplate.convertAndSend(
        "/topic/rooms/" + roomId + "/tasks",
        message
    );
  }

  @MessageMapping("/rooms/join")
  @SendToUser(value = "/queue/room-assigned", broadcast = false)
  public ApiResponse<RoomInfoResponse> onJoin(SimpMessageHeaderAccessor headers) {
    if (!(headers.getUser() instanceof Authentication authentication)
        || !(authentication.getPrincipal() instanceof Long guestId)) {
      throw new ErrorException(ErrorCode.UNAUTHORIZED);
    }

    RoomInfoResponse response;
    try {
      // 마감된 예약 좌석을 반납하고 실제 남은 정원으로 배정을 판단한다.
      recoveryService.expireDueGraces();
      response = roomService.joinRoom(guestId);
    } catch (ErrorException e) {
      throw e;
    } catch (RuntimeException e) {
      log.error("방 입장 처리 실패. guestId={}", guestId, e);
      throw new ErrorException(ErrorCode.INTERNAL_SERVER_ERROR, e);
    }
    log.info("방 참여: guestId={}, roomId={}", guestId, response.roomId());
    return ApiResponse.ok(response);
  }

  @MessageExceptionHandler(ErrorException.class)
  @SendToUser(value = "/queue/room-assigned", broadcast = false)
  public ApiResponse<Void> handleRoomError(ErrorException exception) {
    return ApiResponse.error(exception.getErrorCode());
  }
}
