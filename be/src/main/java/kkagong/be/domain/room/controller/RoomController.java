package kkagong.be.domain.room.controller;

import kkagong.be.domain.room.dto.response.RoomMembershipResponse;
import kkagong.be.domain.room.service.RoomService;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/rooms/me")
@RequiredArgsConstructor
public class RoomController {

  private final RoomService roomService;

  @GetMapping
  public ApiResponse<RoomMembershipResponse> getMembership(@AuthenticationPrincipal Long guestId) {
    return ApiResponse.ok(roomService.getMembership(guestId));
  }

  @DeleteMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void leaveRoom(@AuthenticationPrincipal Long guestId) {
    roomService.leaveRoom(guestId);
  }
}
