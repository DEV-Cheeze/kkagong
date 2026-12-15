package kkagong.be.domain.admin.controller;

import kkagong.be.domain.admin.dto.response.AdminReportListResponse;
import kkagong.be.domain.admin.service.AdminReportService;
import kkagong.be.domain.report.enums.ReportStatus;
import kkagong.be.domain.report.enums.ReportType;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/reports")
public class AdminReportController {

  private final AdminReportService adminReports;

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
}
