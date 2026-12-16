package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import kkagong.be.domain.admin.dto.request.AdminReportReviewRequest;
import kkagong.be.domain.admin.dto.response.AdminReportAssignmentResponse;
import kkagong.be.domain.admin.dto.response.AdminReportDetailResponse;
import kkagong.be.domain.admin.dto.response.AdminReportDetailResponse.CurrentTarget;
import kkagong.be.domain.admin.dto.response.AdminReportListResponse;
import kkagong.be.domain.admin.dto.response.AdminReportResolutionResponse;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.Decision;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.AdminReportQueryRepository;
import kkagong.be.domain.admin.repository.CaseEvidenceRetentionRepository;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.notification.enums.GuestNotificationType;
import kkagong.be.domain.notification.event.GuestNotificationRequested;
import kkagong.be.domain.report.entity.Report;
import kkagong.be.domain.report.enums.ReportResultType;
import kkagong.be.domain.report.enums.ReportStatus;
import kkagong.be.domain.report.enums.ReportType;
import kkagong.be.domain.report.repository.ReportRepository;
import kkagong.be.domain.room.repository.RoomStateRepository;
import kkagong.be.domain.sanction.repository.GuestSanctionRepository;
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
public class AdminReportService {

  private static final int MAX_PAGE_SIZE = 100;

  private final AdminReportQueryRepository reportQueries;
  private final ReportRepository reports;
  private final GuestSanctionRepository sanctions;
  private final OperatorAccountRepository operatorAccounts;
  private final CaseEvidenceRetentionRepository retentions;
  private final CaseEvidencePurgePlanner evidencePurgePlanner;
  private final RoomStateRepository roomStateRepository;
  private final RoomManager roomManager;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public AdminReportListResponse getReports(Long reportId, Long targetGuestId, String targetNickname,
      ReportType type, ReportStatus status, int page, int size) {
    // 조회하기 전에 페이지 범위와 검색에 사용할 식별자를 확인한다.
    if (page < 0 || size < 1 || size > MAX_PAGE_SIZE
        || (reportId != null && reportId < 1) || (targetGuestId != null && targetGuestId < 1)) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 대상 닉네임의 앞뒤 공백을 제거하고 목록과 전체 건수를 같은 DB 스냅샷에서 읽는다.
    String nicknameKeyword = targetNickname == null ? "" : targetNickname.strip();
    var result = reportQueries.findReports(reportId, targetGuestId, nicknameKeyword, type, status,
        PageRequest.of(page, size));
    return new AdminReportListResponse(result.getContent(), result.getNumber(), result.getSize(),
        result.getTotalElements(), result.getTotalPages());
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public AdminReportDetailResponse getReport(long reportId, long operatorId, OperatorRole operatorRole) {
    // 조회 권한과 신고 존재 여부를 같은 DB 스냅샷에서 판정한다.
    var report = reportQueries.findAccessibleReport(reportId, operatorId, operatorRole == OperatorRole.ADMIN)
        .orElseThrow(() -> new ErrorException(
            reports.existsById(reportId) ? ErrorCode.FORBIDDEN : ErrorCode.REPORT_NOT_FOUND));
    var summary = report.summary();

    // 원문 열람이 허용되고 대상 계정이 있는 경우에만 현재 방 배정과 공개 정보를 읽는다.
    var currentTarget = findCurrentTarget(summary.target().guestId());
    return new AdminReportDetailResponse(summary.reportId(), summary.type(), summary.status(), summary.createdAt(),
        summary.assigneeOperatorId(), report.assignedAt(), report.description(), report.incident(), currentTarget,
        report.internalReview(), report.resultType(), report.publicResult(), summary.resolvedAt());
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public AdminReportAssignmentResponse assignToSelf(long reportId, long operatorId, long sessionVersion) {
    var report = lockReport(reportId);
    var operator = requireSessionOperator(operatorId, sessionVersion);

    // 최초 응답과 재조회한 배정 시각이 일치하도록 DB와 같은 마이크로초 정밀도를 사용한다.
    report.assignTo(operator, clock.instant().truncatedTo(ChronoUnit.MICROS));
    return new AdminReportAssignmentResponse(report.getReportId(), report.getStatus(),
        report.getAssignee().getOperatorId(), report.getAssignedAt());
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void updateReview(long reportId, long operatorId, long sessionVersion, AdminReportReviewRequest request) {
    var report = lockReport(reportId);
    var operator = requireSessionOperator(operatorId, sessionVersion);

    // 생략한 필드는 잠금 획득 후 읽은 최신 값을 유지하고, 전달된 필드는 null까지 반영한다.
    String internalReview = request.isInternalReviewPresent() ? request.getInternalReview() : report.getInternalReview();
    String publicResult = request.isPublicResultPresent() ? request.getPublicResult() : report.getPublicResult();
    report.updateReview(operator, internalReview, publicResult);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public AdminReportResolutionResponse resolve(long reportId, long operatorId, long sessionVersion,
      ReportResultType resultType) {
    // 검토 저장과 같은 신고 행을 잠근 뒤 최신 내용과 운영 세션을 확인한다.
    var report = lockReport(reportId);
    var operator = requireSessionOperator(operatorId, sessionVersion);

    boolean alreadyResolved = report.getResolvedAt() != null;
    // 새 조치 적용을 확정할 때만, 신고 행 잠금 안에서 신고와 대상이 모두 일치하는 제재를 확인한다.
    report.resolve(operator, resultType, clock.instant().truncatedTo(ChronoUnit.MICROS), () -> {
      var target = report.getTarget();
      return target != null && sanctions.existsByReport_ReportIdAndGuest_GuestId(reportId, target.getGuestId());
    });
    // 신고 행 잠금 안에서 이미 승인된 원문의 파기 기한을 처리 완료 시각으로 채운다.
    var approval = retentions.findByReport_ReportIdAndDecision(reportId, Decision.APPROVED);
    approval.ifPresent(CaseEvidenceRetention::recordPurgeDeadlineAfterCompletion);

    var reporter = report.getReporter();
    boolean accountDeleted = reporter == null || report.getTarget() == null;
    Instant approvedPurgeAt = approval.map(CaseEvidenceRetention::getPurgeAt).orElse(null);
    Instant now = clock.instant();
    // 신고자나 대상이 삭제된 상태에서 처음 완료하면 원문의 보관 여부를 판정한다.
    if (!alreadyResolved && accountDeleted) {
      evidencePurgePlanner.classifyCompletedReport(report, approvedPurgeAt, now);
    }
    if (!alreadyResolved && reporter != null) {
      // 대상 계정이 삭제돼도 신고자가 남아 있으면 최초 확정에 대한 알림을 받는다.
      events.publishEvent(new GuestNotificationRequested(reporter.getGuestId(), GuestNotificationType.REPORT_RESOLVED,
          reportId, report.getResolvedAt()));
    }

    // 확정 요청을 다시 보내도 열람 기한이 지난 결과 문구가 노출되지 않도록 한다.
    boolean resultReadable = report.getOriginalPurgedAt() == null
        && CaseEvidenceRetention.allowsReadAt(accountDeleted, report.getResolvedAt(), approvedPurgeAt, now);
    return new AdminReportResolutionResponse(report.getReportId(), report.getStatus(), report.getResultType(),
        resultReadable ? report.getPublicResult() : null, report.getResolvedAt());
  }

  private Report lockReport(long reportId) {
    // 배정·검토 저장·결과 확정에 같은 행 잠금을 사용하고 트랜잭션이 끝날 때까지 유지한다.
    return reports.findByIdForUpdate(reportId).orElseThrow(() -> new ErrorException(ErrorCode.REPORT_NOT_FOUND));
  }

  private OperatorAccount requireSessionOperator(long operatorId, long sessionVersion) {
    // 행 잠금을 기다리는 사이 운영자 계정이나 세션 버전이 무효화됐는지 확인한다.
    return operatorAccounts.findById(operatorId)
        .filter(account -> account.isEnabled() && account.getSessionVersion() == sessionVersion)
        .orElseThrow(() -> new ErrorException(ErrorCode.UNAUTHORIZED));
  }

  private CurrentTarget findCurrentTarget(Long guestId) {
    if (guestId == null) {
      return null;
    }

    // 방의 공개 상태와 동일한 조건으로 작업명을 읽고, 현재 방 배정이 있을 때 공개 작업명을 담는다.
    return roomStateRepository.findParticipantProfiles(Set.of(guestId)).stream().findFirst().map(profile -> {
      Long roomId = roomManager.findParticipation(guestId).map(RoomParticipant::roomId).orElse(null);
      String publicTaskTitle = roomId == null ? null : profile.getCurrentTaskTitle();
      return new CurrentTarget(guestId, roomId, profile.getNickname(), publicTaskTitle);
    }).orElse(null);
  }
}
