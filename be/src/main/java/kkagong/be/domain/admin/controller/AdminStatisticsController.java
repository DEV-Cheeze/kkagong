package kkagong.be.domain.admin.controller;

import java.time.LocalDate;
import kkagong.be.domain.admin.dto.response.AdminDailyFocusStatisticsResponse;
import kkagong.be.domain.admin.dto.response.AdminPeriodStatisticsResponse;
import kkagong.be.domain.admin.dto.response.AdminRealtimeStatisticsResponse;
import kkagong.be.domain.admin.enums.StatisticsUnit;
import kkagong.be.domain.admin.service.AdminStatisticsService;
import kkagong.be.domain.admin.service.DailyFocusStatisticsService;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/statistics")
public class AdminStatisticsController {

  private final AdminStatisticsService statistics;
  private final DailyFocusStatisticsService focusStatistics;

  @GetMapping("/realtime")
  public ApiResponse<AdminRealtimeStatisticsResponse> getRealtime() {
    // 관리자 인가를 거친 요청에 현재 수집된 통계를 반환한다.
    return ApiResponse.ok(statistics.getRealtime());
  }

  @GetMapping("/focus")
  public ApiResponse<AdminDailyFocusStatisticsResponse> getDailyFocus(
      @RequestParam(name = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
      LocalDate date) {
    // 날짜를 생략하면 서울 기준 오늘의 집중 통계를 반환한다.
    return ApiResponse.ok(focusStatistics.getDailyFocus(date));
  }

  @GetMapping("/period")
  public ApiResponse<AdminPeriodStatisticsResponse> getPeriod(
      @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
      LocalDate from,
      @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
      LocalDate to,
      @RequestParam(name = "unit", defaultValue = "DAY") StatisticsUnit unit) {
    // 조회·비교 기간의 일별 통계와 요청 단위에 맞춘 집계 결과를 반환한다.
    return ApiResponse.ok(statistics.getPeriod(from, to, unit));
  }
}
