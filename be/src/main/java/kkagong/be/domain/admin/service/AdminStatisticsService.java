package kkagong.be.domain.admin.service;

import static java.util.stream.Collectors.toMap;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.LongStream;
import kkagong.be.domain.admin.dto.response.AdminPeriodStatisticsResponse;
import kkagong.be.domain.admin.dto.response.AdminPeriodStatisticsResponse.ActivityPeak;
import kkagong.be.domain.admin.dto.response.AdminPeriodStatisticsResponse.DailyStatistics;
import kkagong.be.domain.admin.dto.response.AdminPeriodStatisticsResponse.DateRange;
import kkagong.be.domain.admin.dto.response.AdminRealtimeStatisticsResponse;
import kkagong.be.domain.admin.entity.DailyGuestIssuance;
import kkagong.be.domain.admin.entity.DailyGuestRevisit;
import kkagong.be.domain.admin.entity.DailyServiceActivityPeak;
import kkagong.be.domain.admin.enums.StatisticsUnit;
import kkagong.be.domain.admin.repository.DailyGuestIssuanceRepository;
import kkagong.be.domain.admin.repository.DailyGuestRevisitRepository;
import kkagong.be.domain.admin.repository.DailyServiceActivityPeakRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.metrics.RecentGuestActivity;
import kkagong.be.global.metrics.RecentHttpResponseTimes;
import kkagong.be.global.room.RoomManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminStatisticsService {

  private static final ZoneId SEOUL_ZONE = ZoneId.of("Asia/Seoul");
  private static final int MAX_PERIOD_DAYS = 30;

  private final RecentGuestActivity guestActivity;
  private final RoomManager roomManager;
  private final RecentHttpResponseTimes httpResponseTimes;
  private final DailyGuestIssuanceRepository issuances;
  private final DailyGuestRevisitRepository revisits;
  private final DailyServiceActivityPeakRepository activityPeaks;
  private final DailyFocusStatisticsService focusStatistics;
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

  @Transactional(readOnly = true)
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

    // 비교 기간의 첫날부터 조회 기간의 마지막 날까지 날짜를 순서대로 만든다.
    LocalDate previousStart = start.minusDays(dayCount);
    List<LocalDate> dates = LongStream.range(0, dayCount * 2)
        .mapToObj(previousStart::plusDays)
        .toList();
    List<DailyStatistics> days = readDailyStatistics(dates, today);

    // 한 번에 읽은 결과를 조회 시작일 기준으로 나눠 각 기간에 담는다.
    int periodLength = Math.toIntExact(dayCount);
    DateRange current = new DateRange(start, end, dayCount, days.subList(periodLength, days.size()));
    DateRange previous = new DateRange(previousStart, start.minusDays(1), dayCount,
        days.subList(0, periodLength));
    return new AdminPeriodStatisticsResponse(unit, current, previous);
  }

  private List<DailyStatistics> readDailyStatistics(List<LocalDate> dates, LocalDate today) {
    // 발급·재방문과 두 최고값의 관측 시각을 날짜 키로 한꺼번에 조회한다.
    var issuedByDate = issuances.findAllById(dates).stream()
        .collect(toMap(DailyGuestIssuance::getStatDate, DailyGuestIssuance::getIssuedCount));
    var revisitsByDate = revisits.findAllById(dates).stream()
        .collect(toMap(DailyGuestRevisit::getStatDate, DailyGuestRevisit::getRevisitCount));
    var peaksByDate = activityPeaks.findAllById(dates).stream()
        .collect(toMap(DailyServiceActivityPeak::getStatDate,
            peak -> new ActivityPeak(peak.getPeakOpenRoomCount(), peak.getPeakOpenRoomAt(),
                peak.getPeakConnectedGuestCount(), peak.getPeakConnectedGuestAt())));

    // 집중 통계는 일별 조회와 같은 마감·잠정 집계 기준을 적용한다.
    var focusByDate = focusStatistics.getDailyFocusByDate(dates, today);

    // 날짜 목록을 기준으로 합쳐 수집 공백은 null, 기록된 0은 0으로 반환한다.
    return dates.stream()
        .map(date -> new DailyStatistics(date, issuedByDate.get(date), revisitsByDate.get(date),
            peaksByDate.get(date), focusByDate.get(date)))
        .toList();
  }
}
