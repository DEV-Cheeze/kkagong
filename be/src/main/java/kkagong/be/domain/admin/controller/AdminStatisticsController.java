package kkagong.be.domain.admin.controller;

import kkagong.be.domain.admin.dto.response.AdminRealtimeStatisticsResponse;
import kkagong.be.domain.admin.service.AdminStatisticsService;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/statistics")
public class AdminStatisticsController {

  private final AdminStatisticsService statistics;

  @GetMapping("/realtime")
  public ApiResponse<AdminRealtimeStatisticsResponse> getRealtime() {
    // 관리자 인가를 거친 요청에 현재 수집된 통계를 반환한다.
    return ApiResponse.ok(statistics.getRealtime());
  }
}
