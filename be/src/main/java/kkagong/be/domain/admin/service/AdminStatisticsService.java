package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import kkagong.be.domain.admin.dto.response.AdminPeriodStatisticsResponse;
import kkagong.be.domain.admin.dto.response.AdminPeriodStatisticsResponse.DateRange;
import kkagong.be.domain.admin.dto.response.AdminRealtimeStatisticsResponse;
import kkagong.be.domain.admin.enums.StatisticsUnit;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.metrics.RecentGuestActivity;
import kkagong.be.global.metrics.RecentHttpResponseTimes;
import kkagong.be.global.room.RoomManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AdminStatisticsService {

  private static final ZoneId SEOUL_ZONE = ZoneId.of("Asia/Seoul");
  private static final int MAX_PERIOD_DAYS = 30;

  private final RecentGuestActivity guestActivity;
  private final RoomManager roomManager;
  private final RecentHttpResponseTimes httpResponseTimes;
  private final Clock clock;

  public AdminRealtimeStatisticsResponse getRealtime() {
    Instant measuredAt = clock.instant();
    // 조회 기준 시각 전 2분 창에서 정상 신호를 보낸 고유 게스트를 센다.
    long activeGuestCount = guestActivity.activeGuestCount(measuredAt);
    // 현재 열린 방은 기존 방 관리자의 집계값을 사용한다.
    int openRoomCount = roomManager.activeRoomCount();
    // 완료된 HTTP 요청의 최근 1시간 평균을 밀리초로 반환한다.
    Double averageHttpResponseMs = httpResponseTimes.averageResponseMs();

    return new AdminRealtimeStatisticsResponse(
        measuredAt, activeGuestCount, openRoomCount, averageHttpResponseMs);
  }

  public AdminPeriodStatisticsResponse getPeriod(LocalDate from, LocalDate to, StatisticsUnit unit) {
    // 양쪽 날짜를 함께 받거나, 모두 생략한 경우 서울 기준 오늘을 사용한다.
    if ((from == null) != (to == null)) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    LocalDate today = LocalDate.ofInstant(clock.instant(), SEOUL_ZONE);
    LocalDate start = from == null ? today : from;
    LocalDate end = to == null ? today : to;

    // 시작일과 종료일을 포함해 최대 30일이며, 직전 기간도 표현 가능한 날짜여야 한다.
    long dayCount = ChronoUnit.DAYS.between(start, end) + 1;
    if (dayCount < 1 || dayCount > MAX_PERIOD_DAYS || start.isBefore(LocalDate.MIN.plusDays(dayCount))) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 요청 시작일 바로 전날부터 같은 일수만큼을 비교 기간으로 사용한다.
    DateRange current = new DateRange(start, end, dayCount);
    DateRange previous = new DateRange(start.minusDays(dayCount), start.minusDays(1), dayCount);
    return new AdminPeriodStatisticsResponse(unit, current, previous);
  }
}
