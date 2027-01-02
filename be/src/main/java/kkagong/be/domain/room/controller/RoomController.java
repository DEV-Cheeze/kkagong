package kkagong.be.domain.room.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;
import kkagong.be.domain.guest.enums.DrinkType;
import kkagong.be.domain.guest.service.GuestSessionRecoveryService;
import kkagong.be.domain.room.dto.request.RoomCoffeeRequest;
import kkagong.be.domain.room.dto.request.RoomSeatSelectionRequest;
import kkagong.be.domain.room.dto.request.RoomTablePropRequest;
import kkagong.be.domain.room.dto.response.RoomMembershipResponse;
import kkagong.be.domain.room.dto.response.RoomParticipantProfileResponse;
import kkagong.be.domain.room.dto.response.RoomStateResponse;
import kkagong.be.domain.room.service.RoomService;
import kkagong.be.domain.room.service.RoomStateService;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/rooms")
@RequiredArgsConstructor
public class RoomController {

  private final RoomService roomService;
  private final RoomStateService roomStateService;
  private final GuestSessionRecoveryService recoveryService;

  @GetMapping("/me")
  public ApiResponse<RoomMembershipResponse> getMembership(@AuthenticationPrincipal Long guestId) {
    // 정기 검사 전에 조회해도 마감에 도달한 배정은 반납한 뒤 응답한다.
    recoveryService.expireGraceIfDue(guestId);
    return ApiResponse.ok(roomService.getMembership(guestId));
  }

  @PatchMapping("/me/seat")
  public ApiResponse<RoomMembershipResponse> selectSeat(@AuthenticationPrincipal Long guestId,
      @Valid @RequestBody RoomSeatSelectionRequest request) {
    recoveryService.expireDueGraces();
    // 화면의 좌석 번호는 1부터 시작하고 기존 방 상태의 seatIndex는 0부터 시작한다.
    return ApiResponse.ok(roomService.selectSeat(guestId, request.participationId(),
        request.seatNumber().intValueExact() - 1));
  }

  @PatchMapping("/me/table-prop")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void updateTableProp(@AuthenticationPrincipal Long guestId,
      @Valid @RequestBody RoomTablePropRequest request) {
    recoveryService.expireGraceIfDue(guestId);
    roomService.updateTableProp(guestId, request.participationId(), request.expectedRevision(),
        request.tableProp());
  }

  @PatchMapping("/me/coffee")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void updateCoffee(@AuthenticationPrincipal Long guestId,
      @Valid @RequestBody RoomCoffeeRequest request) {
    recoveryService.expireGraceIfDue(guestId);
    roomService.updateCoffee(guestId, request.participationId(), request.remainingMs(), request.drainingMs());
  }

  @PostMapping("/me/coffee-orders")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void announceCoffeeOrder(@AuthenticationPrincipal Long guestId,
      @RequestParam("participationId") UUID participationId, @RequestParam("drinkType") DrinkType drinkType) {
    recoveryService.expireGraceIfDue(guestId);
    roomService.announceCoffeeOrder(guestId, participationId, drinkType);
  }

  @PostMapping("/me/cheer-notes")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void sendCheerNote(@AuthenticationPrincipal Long guestId,
      @Valid @RequestBody CheerNoteRequest request) {
    recoveryService.expireDueGraces();
    roomService.sendCheerNote(guestId, request.participationId(), request.recipientId(),
        request.messageId(), request.paperId());
  }

  public record CheerNoteRequest(
      @NotNull UUID participationId,
      @NotNull UUID recipientId,
      @NotNull @Pattern(regexp = "focus|rest|well-done|welcome|cheer|luck") String messageId,
      @NotNull @Pattern(regexp = "plain|sticky|torn|toast|snow|prism|pink|blue") String paperId
  ) {}

  @DeleteMapping("/me")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void leaveRoom(@AuthenticationPrincipal Long guestId) {
    roomService.leaveRoom(guestId);
  }

  @GetMapping("/{roomId}/state")
  public ApiResponse<RoomStateResponse> getRoomState(@AuthenticationPrincipal Long guestId,
      @PathVariable("roomId") long roomId) {
    // 만료된 좌석을 공개 명단에서 제거한 다음 방 상태를 읽는다.
    recoveryService.expireDueGraces();
    // URL의 방 번호에 대한 접근 권한은 쿠키로 인증된 게스트의 배정으로 판정한다.
    return ApiResponse.ok(roomStateService.getRoomState(guestId, roomId));
  }

  @GetMapping("/{roomId}/participants/{participationId}/profile")
  public ApiResponse<RoomParticipantProfileResponse> getParticipantProfile(
      @AuthenticationPrincipal Long guestId, @PathVariable("roomId") long roomId,
      @PathVariable("participationId") UUID participationId) {
    recoveryService.expireGraceIfDue(guestId);
    return ApiResponse.ok(roomStateService.getParticipantProfile(guestId, roomId, participationId));
  }
}
