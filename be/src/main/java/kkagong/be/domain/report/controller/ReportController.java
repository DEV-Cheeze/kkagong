package kkagong.be.domain.report.controller;

import jakarta.validation.Valid;
import kkagong.be.domain.report.dto.request.ReportCreateRequest;
import kkagong.be.domain.report.dto.response.ReportCreateResponse;
import kkagong.be.domain.report.service.ReportSubmissionService;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reports")
@RequiredArgsConstructor
public class ReportController {

  private final ReportSubmissionService reportSubmissionService;

  @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<ReportCreateResponse> submitReport(
      @AuthenticationPrincipal Long guestId, @Valid @RequestBody ReportCreateRequest request) {
    // 쿠키로 인증한 게스트의 신고를 저장하고 신고 ID와 접수 상태를 반환한다.
    return ApiResponse.create(reportSubmissionService.submit(guestId, request));
  }
}
