package kkagong.be.domain.room.service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import kkagong.be.domain.guest.dto.GuestProfile;
import kkagong.be.domain.guest.service.FocusSummaryService;
import kkagong.be.domain.guest.service.FocusSummaryService.VisitFocusSnapshot;
import kkagong.be.domain.room.dto.ParticipantProfile;
import kkagong.be.domain.room.dto.response.RoomStateResponse;
import kkagong.be.domain.room.dto.response.RoomStateResponse.Participant;
import kkagong.be.domain.room.dto.response.RoomStateResponse.PublicTimer;
import kkagong.be.domain.room.repository.RoomStateRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.room.RoomParticipant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class RoomStateService {

  private final RoomManager roomManager;
  private final RoomStateRepository roomStateRepository;
  private final FocusSummaryService focusSummaryService;

  public RoomStateResponse getRoomState(long guestId, long roomId) {
    RoomParticipant viewer;
    Map<Long, RoomParticipant> participants;
    long revision;
    synchronized (roomManager) {
      // 같은 락에서 방 배정을 검사하고 참여자 목록과 통지 재적용 기준을 함께 읽는다.
      viewer = roomManager.findParticipation(guestId)
          .filter(participant -> participant.roomId() == roomId)
          .orElseThrow(() -> new ErrorException(ErrorCode.ROOM_ACCESS_DENIED));
      participants = roomManager.findParticipantsByRoomId(roomId);
      revision = roomManager.requireRoom(roomId).getRevision();
    }

    // DB와 게스트별 타이머 조회는 방 락 밖에서 처리해 입장·퇴장을 막지 않는다.
    List<Participant> publicState = roomStateRepository.findParticipantProfiles(participants.keySet())
        .stream()
        .map(profile -> toParticipant(participants.get(profile.getGuestId()), profile))
        .sorted(Comparator.comparingInt(Participant::seatIndex))
        .toList();

    synchronized (roomManager) {
      // 조회 도중 퇴장하거나 다시 입장한 사람의 이전 참여를 걸러낸다.
      if (!isCurrentParticipation(viewer)) {
        throw new ErrorException(ErrorCode.ROOM_ACCESS_DENIED);
      }
      // 합치는 동안 발생한 통지도 재적용할 수 있도록 최초 목록을 읽은 순번을 반환한다.
      return new RoomStateResponse(roomId, revision, publicState.stream()
          .filter(state -> isCurrentParticipation(participants.get(state.guestId())))
          .toList());
    }
  }

  private Participant toParticipant(RoomParticipant participant, ParticipantProfile profile) {
    // 한 시점에 읽은 타이머와 방문 집중값을 좌석 및 공개 프로필에 결합한다.
    VisitFocusSnapshot visit = focusSummaryService.getVisitFocusSnapshot(participant.guestId());
    GuestProfile guestProfile = new GuestProfile(
        profile.getNickname(), profile.getCharacterType(), profile.getDrinkType());
    PublicTimer timer = PublicTimer.from(visit.timerState(), profile.getFocusMinutes(),
        visit.serverNow());
    return new Participant(participant.guestId(), participant.participationId(),
        participant.seatIndex(), guestProfile, timer, visit.visitStartedAt(), visit.visitFocusMs(),
        profile.getCurrentTaskTitle());
  }

  private boolean isCurrentParticipation(RoomParticipant participant) {
    return roomManager.findParticipation(participant.guestId())
        .filter(participant::equals)
        .isPresent();
  }
}
