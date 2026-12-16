package kkagong.be.domain.admin.controller;

import jakarta.validation.Valid;
import kkagong.be.domain.admin.dto.request.AdminEvidenceRetentionProposalRequest;
import kkagong.be.domain.admin.dto.request.AdminReportResolveRequest;
import kkagong.be.domain.admin.dto.request.AdminReportReviewRequest;
import kkagong.be.domain.admin.dto.response.AdminEvidenceRetentionProposalResponse;
import kkagong.be.domain.admin.dto.response.AdminReportAssignmentResponse;
import kkagong.be.domain.admin.dto.response.AdminReportDetailResponse;
import kkagong.be.domain.admin.dto.response.AdminReportListResponse;
import kkagong.be.domain.admin.dto.response.AdminReportResolutionResponse;
import kkagong.be.domain.admin.service.AdminEvidenceRetentionService;
import kkagong.be.domain.admin.service.AdminReportService;
import kkagong.be.domain.report.enums.ReportStatus;
import kkagong.be.domain.report.enums.ReportType;
import kkagong.be.global.response.ApiResponse;
import kkagong.be.global.security.OperatorPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/reports")
public class AdminReportController {

  private final AdminReportService adminReports;
  private final AdminEvidenceRetentionService evidenceRetentions;

  @GetMapping
  public ApiResponse<AdminReportListResponse> getReports(
      @RequestParam(name = "reportId", required = false) Long reportId,
      @RequestParam(name = "targetGuestId", required = false) Long targetGuestId,
      @RequestParam(name = "targetNickname", required = false) String targetNickname,
      @RequestParam(name = "type", required = false) ReportType type,
      @RequestParam(name = "status", required = false) ReportStatus status,
      @RequestParam(name = "page", defaultValue = "0") int page,
      @RequestParam(name = "size", defaultValue = "20") int size) {
    // 운영 세션으로 인증한 관리자와 매니저에게 조건에 맞는 신고 목록과 페이지 정보를 반환한다.
    return ApiResponse.ok(adminReports.getReports(reportId, targetGuestId, targetNickname, type, status, page, size));
  }

  @GetMapping("/{reportId}")
  public ApiResponse<AdminReportDetailResponse> getReport(
      @AuthenticationPrincipal OperatorPrincipal operator, @PathVariable("reportId") long reportId) {
    // 운영 세션에서 확인한 운영자 ID와 역할로 신고 상세의 열람 권한을 확인한다.
    return ApiResponse.ok(adminReports.getReport(reportId, operator.getOperatorId(), operator.getRole()));
  }

  @PutMapping("/{reportId}/assignee")
  public ApiResponse<AdminReportAssignmentResponse> assignToSelf(
      @AuthenticationPrincipal OperatorPrincipal operator, @PathVariable("reportId") long reportId) {
    // 운영 세션으로 인증된 본인을 담당자로 배정한다.
    return ApiResponse.ok(adminReports.assignToSelf(reportId, operator.getOperatorId(), operator.getSessionVersion()));
  }

  @PatchMapping("/{reportId}/review")
  public ApiResponse<Void> updateReview(@AuthenticationPrincipal OperatorPrincipal operator,
      @PathVariable("reportId") long reportId, @RequestBody AdminReportReviewRequest request) {
    // 인증된 운영자와 요청에 포함된 검토 필드를 서비스로 넘긴다.
    adminReports.updateReview(reportId, operator.getOperatorId(), operator.getSessionVersion(), request);
    return ApiResponse.ok_noContent();
  }

  @PostMapping("/{reportId}/resolve")
  public ApiResponse<AdminReportResolutionResponse> resolve(@AuthenticationPrincipal OperatorPrincipal operator,
      @PathVariable("reportId") long reportId, @Valid @RequestBody AdminReportResolveRequest request) {
    // 운영 세션의 운영자와 요청한 결과 유형을 넘기고 저장된 확정 결과를 반환한다.
    return ApiResponse.ok(adminReports.resolve(reportId, operator.getOperatorId(), operator.getSessionVersion(),
        request.resultType()));
  }

  @PostMapping("/{reportId}/retention-proposals")
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<AdminEvidenceRetentionProposalResponse> proposeRetention(
      @AuthenticationPrincipal OperatorPrincipal operator, @PathVariable("reportId") long reportId,
      @Valid @RequestBody AdminEvidenceRetentionProposalRequest request) {
    // 운영 세션으로 확인한 매니저와 필수 사유로 신고 원문의 보관 제안을 생성한다.
    return ApiResponse.create(evidenceRetentions.proposeReport(reportId, operator.getOperatorId(),
        operator.getSessionVersion(), request.reason()));
  }
}
