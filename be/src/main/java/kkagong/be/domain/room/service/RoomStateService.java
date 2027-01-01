package kkagong.be.domain.room.service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kkagong.be.domain.guest.dto.GuestProfile;
import kkagong.be.domain.guest.dto.response.FocusHistoryResponse.DailyFocus;
import kkagong.be.domain.guest.repository.GuestIdentityRepository;
import kkagong.be.domain.guest.service.FocusSummaryService;
import kkagong.be.domain.guest.service.FocusSummaryService.VisitFocusSnapshot;
import kkagong.be.domain.room.dto.ParticipantNotebookRow;
import kkagong.be.domain.room.dto.ParticipantProfile;
import kkagong.be.domain.room.dto.response.RoomParticipantProfileResponse;
import kkagong.be.domain.room.dto.response.RoomParticipantProfileResponse.Task;
import kkagong.be.domain.room.dto.response.RoomParticipantProfileResponse.TodayTasks;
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

  private static final ZoneId SEOUL_ZONE = ZoneId.of("Asia/Seoul");

  private final RoomManager roomManager;
  private final RoomStateRepository roomStateRepository;
  private final FocusSummaryService focusSummaryService;
  private final GuestIdentityRepository guestIdentityRepository;

  public RoomParticipantProfileResponse getParticipantProfile(long guestId, long roomId,
      UUID participationId) {
    RoomParticipant viewer;
    RoomParticipant target;
    synchronized (roomManager) {
      viewer = requireRoomParticipant(guestId, roomId);
      // 화면을 열어 둔 동안 재입장했다면 이전 참여 ID로 새 배정의 정보를 열람할 수 없다.
      target = roomManager.findParticipantsByRoomId(roomId).values().stream()
          .filter(participant -> participationId.equals(participant.participationId()))
          .findFirst()
          .orElseThrow(() -> new ErrorException(ErrorCode.ROOM_ACCESS_DENIED));
    }

    // 방 락 밖에서 선택된 참여자 한 명의 공개 정보와 오늘 목록을 조회한다.
    VisitFocusSnapshot visit = focusSummaryService.getVisitFocusSnapshot(target.guestId());
    LocalDate today = LocalDate.ofInstant(visit.serverNow(), SEOUL_ZONE);
    var rows = roomStateRepository.findParticipantNotebook(target.guestId(), today);
    if (rows.isEmpty()) {
      throw new ErrorException(ErrorCode.ROOM_ACCESS_DENIED);
    }
    ParticipantNotebookRow profile = rows.getFirst();
    TodayTasks todayTasks = profile.getShareTodayTasks() ? toTodayTasks(today, rows) : null;
    boolean socialVerified = !guestIdentityRepository.findProvidersByGuestId(target.guestId()).isEmpty();
    LocalDate first = today.withDayOfMonth(1).minusMonths(1);
    List<DailyFocus> dailyFocus = focusSummaryService.getHistory(target.guestId(), first, today)
        .dailyFocus();

    synchronized (roomManager) {
      // 조회 중 어느 쪽이든 자리를 반납했다면 이전 배정으로 읽은 응답을 반환하지 않는다.
      if (!isCurrentParticipation(viewer) || !isCurrentParticipation(target)) {
        throw new ErrorException(ErrorCode.ROOM_ACCESS_DENIED);
      }
    }
    return new RoomParticipantProfileResponse(participationId, toGuestProfile(profile),
        PublicTimer.from(visit.timerState(), profile.getFocusSeconds(), visit.serverNow()),
        visit.visitStartedAt(), visit.visitFocusMs(), profile.getShareCurrentTask(),
        profile.getCurrentTaskTitle(), profile.getShareTodayTasks(), todayTasks, dailyFocus, socialVerified);
  }

  private TodayTasks toTodayTasks(LocalDate today, List<ParticipantNotebookRow> rows) {
    List<Task> incomplete = new ArrayList<>();
    List<Task> completed = new ArrayList<>();
    for (var row : rows) {
      if (row.getTodoId() != null) {
        List<Task> tasks = row.getCompletedAt() == null ? incomplete : completed;
        tasks.add(new Task(row.getTodoId(), row.getTodoTitle()));
      }
    }
    return new TodayTasks(today, incomplete, completed, incomplete.size(), completed.size());
  }

  public RoomStateResponse getRoomState(long guestId, long roomId) {
    RoomParticipant viewer;
    Map<Long, RoomParticipant> participants;
    long revision;
    synchronized (roomManager) {
      // 같은 락에서 방 배정을 검사하고 참여자 목록과 통지 재적용 기준을 함께 읽는다.
      viewer = requireRoomParticipant(guestId, roomId);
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
    GuestProfile guestProfile = toGuestProfile(profile);
    PublicTimer timer = PublicTimer.from(visit.timerState(), profile.getFocusSeconds(),
        visit.serverNow());
    return new Participant(participant.guestId(), participant.participationId(),
        participant.seatIndex(), guestProfile, timer, visit.visitStartedAt(), visit.visitFocusMs(),
        profile.getCurrentTaskTitle(), participant.tableProp(),
        participant.coffee() == null ? null : participant.coffee().snapshot(visit.serverNow()));
  }

  private GuestProfile toGuestProfile(ParticipantProfile profile) {
    return new GuestProfile(profile.getNickname(), profile.getCharacterType(), profile.getDrinkType());
  }

  private RoomParticipant requireRoomParticipant(long guestId, long roomId) {
    return roomManager.findParticipation(guestId)
        .filter(participant -> participant.roomId() == roomId)
        .orElseThrow(() -> new ErrorException(ErrorCode.ROOM_ACCESS_DENIED));
  }

  private boolean isCurrentParticipation(RoomParticipant participant) {
    return roomManager.findParticipation(participant.guestId())
        .filter(participant::sameParticipation)
        .isPresent();
  }
}
