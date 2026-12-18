package kkagong.be.domain.report.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.notification.enums.GuestNotificationType;
import kkagong.be.domain.notification.event.GuestNotificationRequested;
import kkagong.be.domain.report.dto.request.ReportCreateRequest;
import kkagong.be.domain.report.dto.response.ReportCreateResponse;
import kkagong.be.domain.report.entity.Report;
import kkagong.be.domain.report.repository.ReportRepository;
import kkagong.be.domain.room.repository.RoomStateRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.room.RoomParticipant;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ReportSubmissionService {

  private final RoomManager roomManager;
  private final GuestRepository guestRepository;
  private final RoomStateRepository roomStateRepository;
  private final ReportRepository reportRepository;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @Transactional
  public ReportCreateResponse submit(long reporterGuestId, ReportCreateRequest request) {
    RoomParticipant reporter;
    RoomParticipant target;
    synchronized (roomManager) {
      // 인증된 신고자의 방에서 참여 ID가 일치하는 다른 참여자를 찾는다.
      reporter = roomManager.findParticipation(reporterGuestId)
          .orElseThrow(() -> new ErrorException(ErrorCode.FORBIDDEN));
      target = roomManager.findParticipantsByRoomId(reporter.roomId()).values().stream()
          .filter(participant -> participant.guestId() != reporterGuestId)
          .filter(participant -> request.targetParticipationId().equals(participant.participationId()))
          .findFirst()
          .orElseThrow(() -> new ErrorException(ErrorCode.FORBIDDEN));
    }

    // 방 락 밖에서 게스트 행을 확인하고 신고가 저장될 때까지 참조할 계정의 삭제를 막는다.
    long targetGuestId = target.guestId();
    Set<Long> existingGuests = guestRepository.lockExistingGuestIds(List.of(reporterGuestId, targetGuestId));
    if (!existingGuests.contains(reporterGuestId)) {
      throw new ErrorException(ErrorCode.UNAUTHORIZED);
    }
    if (!existingGuests.contains(targetGuestId)) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }

    // 방 상태와 같은 조회 규칙으로 닉네임과 현재 공개 중인 작업명을 읽는다.
    var targetProfile = roomStateRepository.findParticipantProfiles(Set.of(targetGuestId)).stream()
        .findFirst()
        .orElseThrow(() -> new ErrorException(ErrorCode.FORBIDDEN));

    Instant occurredAt;
    synchronized (roomManager) {
      // 조회 도중 퇴장하거나 재입장한 경우를 걸러내고 당시의 참여와 시각을 확정한다.
      if (!reporter.sameParticipation(roomManager.findParticipation(reporterGuestId).orElse(null))
          || !target.sameParticipation(roomManager.findParticipation(targetGuestId).orElse(null))) {
        throw new ErrorException(ErrorCode.FORBIDDEN);
      }
      occurredAt = clock.instant();
    }

    // 엔티티에서 OTHER의 설명을 검증하고 당시 공개 정보와 함께 접수 상태로 저장한다.
    var report = Report.builder()
        .reporter(guestRepository.getReferenceById(reporterGuestId))
        .target(guestRepository.getReferenceById(targetGuestId))
        .type(request.type())
        .description(request.description())
        .occurredAt(occurredAt)
        .roomId(reporter.roomId())
        .targetNickname(targetProfile.getNickname())
        .publicTaskTitle(targetProfile.getCurrentTaskTitle())
        .build();
    var saved = reportRepository.save(report);
    // 신고 접수 알림의 수신자는 신고자다. 신고 저장이 커밋된 뒤에 처리한다.
    events.publishEvent(new GuestNotificationRequested(reporterGuestId, GuestNotificationType.REPORT_RECEIVED,
        saved.getReportId(), occurredAt));
    return new ReportCreateResponse(saved.getReportId(), saved.getStatus());
  }
}
