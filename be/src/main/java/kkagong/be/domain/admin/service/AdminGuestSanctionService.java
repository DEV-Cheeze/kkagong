package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import kkagong.be.domain.admin.dto.request.AdminGuestSanctionReleaseRequest;
import kkagong.be.domain.admin.dto.request.AdminGuestSanctionRequest;
import kkagong.be.domain.admin.dto.response.AdminGuestSanctionHistoryResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestSanctionHistoryResponse.AuditItem;
import kkagong.be.domain.admin.dto.response.AdminGuestSanctionReleaseResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestSanctionResponse;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.notification.enums.GuestNotificationType;
import kkagong.be.domain.notification.event.GuestNotificationRequested;
import kkagong.be.domain.report.entity.Report;
import kkagong.be.domain.report.enums.ReportStatus;
import kkagong.be.domain.report.repository.ReportRepository;
import kkagong.be.domain.sanction.entity.GuestSanction;
import kkagong.be.domain.sanction.entity.GuestSanctionAudit;
import kkagong.be.domain.sanction.enums.GuestSanctionType;
import kkagong.be.domain.sanction.event.FullServiceRestrictionApplied;
import kkagong.be.domain.sanction.event.GuestSanctionManuallyReleased;
import kkagong.be.domain.sanction.event.RoomKickApplied;
import kkagong.be.domain.sanction.event.SharedRoomRestrictionApplied;
import kkagong.be.domain.sanction.repository.GuestSanctionAuditRepository;
import kkagong.be.domain.sanction.repository.GuestSanctionRepository;
import kkagong.be.domain.sanction.service.GuestSanctionReleaseNotifier;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.room.RoomParticipant;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminGuestSanctionService {

  private static final int MAX_HISTORY_PAGE_SIZE = 100;
  private static final Instant MAX_POSTGRES_EXPIRATION = Instant.parse("+294276-12-31T23:59:59.999999Z");

  private final GuestRepository guests;
  private final ReportRepository reports;
  private final OperatorAccountRepository operatorAccounts;
  private final GuestSanctionRepository sanctions;
  private final GuestSanctionAuditRepository sanctionAudits;
  private final GuestSanctionReleaseNotifier releaseNotifier;
  private final RoomManager roomManager;
  private final Clock clock;
  private final ApplicationEventPublisher events;

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public AdminGuestSanctionHistoryResponse getHistory(OperatorRole role, Long guestId, Long reportId, int page, int size) {
    if (role != OperatorRole.ADMIN) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
    if (page < 0 || size < 1 || size > MAX_HISTORY_PAGE_SIZE || (long) page * size > Integer.MAX_VALUE) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 같은 DB 스냅샷과 시각을 사용해 만료된 감사 행을 제외한 페이지와 전체 건수를 반환한다.
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var history = sanctionAudits.findHistory(guestId, reportId, now, PageRequest.of(page, size))
        .map(row -> new AuditItem(row.getAuditId(), row.getSanctionId(), row.getGuestId(), row.getReportId(),
            row.getType(), row.getAction(), row.getActorOperatorId(), row.getActorRole(), row.getReason(),
            row.getCreatedAt(), row.getAppliedAt(), row.getExpiresAt()));
    return new AdminGuestSanctionHistoryResponse(history.getContent(), history.getNumber(), history.getSize(),
        history.getTotalElements(), history.getTotalPages());
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public AdminGuestSanctionResponse apply(long guestId, long operatorId, OperatorRole operatorRole,
      long sessionVersion, AdminGuestSanctionRequest request) {
    requireAllowedSanction(operatorRole, request);

    // 게스트 삭제가 연관 신고의 참조를 변경할 수 있으므로 게스트 행, 신고 행 순서로 잠근다.
    boolean targetExists = guests.lockGuestForUpdate(guestId).isPresent();
    Report report = request.reportId() == null ? null : reports.findByIdForUpdate(request.reportId())
        .orElseThrow(() -> new ErrorException(ErrorCode.REPORT_NOT_FOUND));

    // 잠금 대기 중 폐기된 운영 세션을 거부하고 잠근 신고의 최신 담당자와 대상을 검증한다.
    var operator = requireCurrentOperator(operatorId, operatorRole, sessionVersion);
    validateLinkedReport(report, operator, guestId);
    if (!targetExists) {
      throw new ErrorException(ErrorCode.ADMIN_TARGET_GUEST_NOT_FOUND);
    }
    // 뒤따르는 조치를 적용하기 전에 이미 커밋된 수동 해제의 이용 범위를 확정한다.
    releaseNotifier.observePendingManualReleasesUnderGuestLock(guestId);

    // 강제 퇴장은 현재 좌석의 참여 ID를 저장해 이후 집행에서 같은 배정을 식별할 수 있게 한다.
    UUID targetParticipationId = request.type() == GuestSanctionType.ROOM_KICK
        ? roomManager.findParticipation(guestId).map(RoomParticipant::participationId)
            .orElseThrow(() -> new ErrorException(ErrorCode.GUEST_SANCTION_NO_ROOM_PARTICIPATION))
        : null;

    // 시각은 DB 정밀도로 맞추고 엔티티에서 조치 유형과 기간의 조합을 확인한다.
    Instant appliedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
    Instant expiresAt = request.expiresAt() == null ? null : request.expiresAt().truncatedTo(ChronoUnit.MICROS);
    if (expiresAt != null && expiresAt.isAfter(MAX_POSTGRES_EXPIRATION)) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    var sanction = sanctions.save(GuestSanction.builder()
        .guest(guests.getReferenceById(guestId))
        .report(report)
        .type(request.type())
        .targetParticipationId(targetParticipationId)
        .appliedAt(appliedAt)
        .expiresAt(expiresAt)
        .build());

    // 조치와 적용 감사 이력을 함께 커밋해 감사 저장 실패 시 조치도 롤백한다.
    sanctionAudits.save(new GuestSanctionAudit(sanction, operator.getOperatorId(), operator.getRole(),
        GuestSanctionAudit.Action.APPLY, request.reason(), appliedAt));
    events.publishEvent(new GuestNotificationRequested(guestId, GuestNotificationType.SANCTION_APPLIED,
        sanction.getSanctionId(), appliedAt));

    // 좌석 반납과 타이머 일시정지는 적용 감사까지 커밋된 뒤 수행한다.
    switch (sanction.getType()) {
      case ROOM_KICK -> events.publishEvent(new RoomKickApplied(guestId, sanction.getTargetParticipationId()));
      case SHARED_ROOM_RESTRICTION -> events.publishEvent(new SharedRoomRestrictionApplied(guestId));
      case FULL_SERVICE_RESTRICTION ->
          events.publishEvent(new FullServiceRestrictionApplied(guestId, sanction.getExpiresAt()));
      case WARNING -> {
        // 경고는 위에서 발행한 적용 알림으로 전달한다.
      }
    }
    return new AdminGuestSanctionResponse(sanction.getSanctionId(), guestId, request.reportId(),
        sanction.getType(), sanction.getAppliedAt(), sanction.getExpiresAt(), sanction.getTargetParticipationId());
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public AdminGuestSanctionReleaseResponse release(long guestId, long sanctionId, long operatorId,
      OperatorRole operatorRole, long sessionVersion, AdminGuestSanctionReleaseRequest request) {
    // 해제는 관리자에게만 허용하고, 잠금 대기가 끝난 뒤에도 현재 운영 세션인지 확인한다.
    if (operatorRole != OperatorRole.ADMIN) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
    // 적용과 만료 판정도 같은 게스트 행부터 잠가 남은 제한이 동시에 바뀌지 않게 한다.
    guests.lockGuestForUpdate(guestId)
        .orElseThrow(() -> new ErrorException(ErrorCode.GUEST_SANCTION_NOT_FOUND));
    var sanction = sanctions.findByGuestIdAndSanctionIdForUpdate(guestId, sanctionId)
        .orElseThrow(() -> new ErrorException(ErrorCode.GUEST_SANCTION_NOT_FOUND));
    var operator = requireCurrentOperator(operatorId, operatorRole, sessionVersion);
    releaseNotifier.observePendingManualReleasesUnderGuestLock(guestId);

    // 행 잠금을 획득한 뒤의 시각으로 제한 유형·만료·기존 해제 여부를 검증한다.
    Instant releasedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
    if (!sanction.release(releasedAt)) {
      throw new ErrorException(ErrorCode.GUEST_SANCTION_NOT_ACTIVE);
    }

    // 변경 감지로 저장하는 해제 시각과 해제 감사 이력은 함께 커밋된다.
    sanctionAudits.save(new GuestSanctionAudit(sanction, operator.getOperatorId(), operator.getRole(),
        GuestSanctionAudit.Action.RELEASE, request.reason(), releasedAt));
    // 해제 알림의 이용 범위는 커밋이 성공한 뒤 확인한다.
    events.publishEvent(new GuestSanctionManuallyReleased(guestId));

    // 이후 접근은 남은 유효한 제한으로 판단한다. 일시정지된 타이머는 사용자의 재개 요청을 기다린다.
    return new AdminGuestSanctionReleaseResponse(sanctionId, guestId, sanction.getType(), releasedAt);
  }

  private OperatorAccount requireCurrentOperator(long operatorId, OperatorRole role, long sessionVersion) {
    return operatorAccounts.findById(operatorId)
        .filter(account -> account.isEnabled() && account.getSessionVersion() == sessionVersion
            && account.getRole() == role)
        .orElseThrow(() -> new ErrorException(ErrorCode.UNAUTHORIZED));
  }

  private void requireAllowedSanction(OperatorRole role, AdminGuestSanctionRequest request) {
    // 매니저는 신고에 연결된 경고·강제 퇴장·기간제 공동 카페 제한을 적용할 수 있다.
    if (role == OperatorRole.ADMIN) {
      return;
    }
    boolean permittedType = switch (request.type()) {
      case WARNING, ROOM_KICK -> true;
      case SHARED_ROOM_RESTRICTION -> request.expiresAt() != null;
      case FULL_SERVICE_RESTRICTION -> false;
    };
    if (role != OperatorRole.MANAGER || request.reportId() == null || !permittedType) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
  }

  private void validateLinkedReport(Report report, OperatorAccount operator, long guestId) {
    if (report == null) {
      return;
    }

    // 매니저는 검토 중인 본인 담당 신고에서만 조치할 수 있다.
    if (operator.getRole() == OperatorRole.MANAGER && (report.getStatus() != ReportStatus.UNDER_REVIEW
        || report.getAssignee() == null || !operator.getOperatorId().equals(report.getAssignee().getOperatorId()))) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }

    // 신고를 연결하는 경우 URL의 게스트 ID와 신고에 기록된 대상이 일치해야 한다.
    var target = report.getTarget();
    if (target == null || !target.getGuestId().equals(guestId)) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
  }
}
