package kkagong.be.domain.room.controller;

import kkagong.be.domain.room.dto.response.RoomMembershipResponse;
import kkagong.be.domain.room.dto.response.RoomStateResponse;
import kkagong.be.domain.room.service.RoomService;
import kkagong.be.domain.room.service.RoomStateService;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/rooms")
@RequiredArgsConstructor
public class RoomController {

  private final RoomService roomService;
  private final RoomStateService roomStateService;

  @GetMapping("/me")
  public ApiResponse<RoomMembershipResponse> getMembership(@AuthenticationPrincipal Long guestId) {
    return ApiResponse.ok(roomService.getMembership(guestId));
  }

  @DeleteMapping("/me")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void leaveRoom(@AuthenticationPrincipal Long guestId) {
    roomService.leaveRoom(guestId);
  }

  @GetMapping("/{roomId}/state")
  public ApiResponse<RoomStateResponse> getRoomState(@AuthenticationPrincipal Long guestId,
      @PathVariable("roomId") long roomId) {
    // URL의 방 번호에 대한 접근 권한은 쿠키로 인증된 게스트의 배정으로 판정한다.
    return ApiResponse.ok(roomStateService.getRoomState(guestId, roomId));
  }
}
