package kkagong.be.domain.admin.service;

import static java.time.DayOfWeek.MONDAY;
import static java.time.temporal.TemporalAdjusters.previousOrSame;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toMap;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.stream.LongStream;
import kkagong.be.domain.admin.dto.response.AdminDailyFocusStatisticsResponse;
import kkagong.be.domain.admin.dto.response.AdminDailyFocusStatisticsResponse.Status;
import kkagong.be.domain.admin.dto.response.AdminPeriodStatisticsResponse;
import kkagong.be.domain.admin.dto.response.AdminPeriodStatisticsResponse.ActivityPeak;
import kkagong.be.domain.admin.dto.response.AdminPeriodStatisticsResponse.DailyStatistics;
import kkagong.be.domain.admin.dto.response.AdminPeriodStatisticsResponse.DateRange;
import kkagong.be.domain.admin.dto.response.AdminPeriodStatisticsResponse.PeriodFocusStatistics;
import kkagong.be.domain.admin.dto.response.AdminPeriodStatisticsResponse.StatisticsBucket;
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
import kkagong.be.global.metrics.RecentHttpResponseTimes;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminStatisticsService {

  private static final ZoneId SEOUL_ZONE = ZoneId.of("Asia/Seoul");
  private static final int MAX_PERIOD_DAYS = 30;

  private final GuestStompSessionRegistry guestSessions;
  private final RoomManager roomManager;
  private final RecentHttpResponseTimes httpResponseTimes;
  private final DailyGuestIssuanceRepository issuances;
  private final DailyGuestRevisitRepository revisits;
  private final DailyServiceActivityPeakRepository activityPeaks;
  private final DailyFocusStatisticsService focusStatistics;
  private final Clock clock;

  public AdminRealtimeStatisticsResponse getRealtime() {
    Instant measuredAt = clock.instant();
    // 기간 표본과 같은 기준으로 현재 유효한 STOMP 연결이 있는 게스트를 센다.
    long activeGuestCount = guestSessions.connectedGuestCount(measuredAt);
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
    Instant asOf = clock.instant();
    LocalDate today = LocalDate.ofInstant(asOf, SEOUL_ZONE);
    LocalDate start = from == null ? today : from;
    LocalDate end = to == null ? today : to;

    // 시작일과 종료일을 포함해 최대 30일이며, 직전 기간도 표현 가능한 날짜여야 한다.
    long dayCount = ChronoUnit.DAYS.between(start, end) + 1;
    if (dayCount < 1 || dayCount > MAX_PERIOD_DAYS || start.isBefore(LocalDate.MIN.plusDays(dayCount))) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 비교 기간의 첫날부터 조회 기간의 마지막 날까지 날짜를 순서대로 만든다.
    LocalDate previousStart = start.minusDays(dayCount);
    LocalDate previousEnd = start.minusDays(1);
    List<LocalDate> dates = LongStream.range(0, dayCount * 2)
        .mapToObj(previousStart::plusDays)
        .toList();
    List<DailyStatistics> days = readDailyStatistics(dates, today);

    // 조회·비교 기간을 먼저 나눠 같은 주나 월의 날짜도 각 기간 안에서만 집계한다.
    int periodLength = Math.toIntExact(dayCount);
    var currentDays = days.subList(periodLength, days.size());
    var previousDays = days.subList(0, periodLength);

    // 누적 발급은 두 기간의 시작일보다 앞선 기록까지 각 종료일 기준으로 합산한다.
    var cumulativeIssued = issuances.findCumulativeCounts(end, previousEnd);
    DateRange current = new DateRange(start, end, dayCount,
        cumulativeIssued.getCurrentCount(), currentDays, aggregateBuckets(currentDays, unit));
    DateRange previous = new DateRange(previousStart, previousEnd, dayCount,
        cumulativeIssued.getPreviousCount(), previousDays, aggregateBuckets(previousDays, unit));
    return new AdminPeriodStatisticsResponse(unit, asOf, current, previous);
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

  private List<StatisticsBucket> aggregateBuckets(List<DailyStatistics> days, StatisticsUnit unit) {
    if (unit == StatisticsUnit.DAY) {
      return List.of();
    }

    // 일별 데이터의 서울 날짜를 해당 주의 월요일 또는 달력 월의 첫날로 묶는다.
    var groups = days.stream().collect(groupingBy(day -> unit == StatisticsUnit.WEEK
            ? day.date().with(previousOrSame(MONDAY))
            : day.date().withDayOfMonth(1),
        LinkedHashMap::new, toList()));
    return groups.values().stream().map(this::summarizeBucket).toList();
  }

  private StatisticsBucket summarizeBucket(List<DailyStatistics> days) {
    // 발급은 합산하고 재방문 일평균에는 실제 관측한 날짜만 포함한다.
    Long issuedCount = days.stream().map(DailyStatistics::issuedCount)
        .filter(Objects::nonNull).reduce(Math::addExact).orElse(null);
    var revisitAverage = days.stream().map(DailyStatistics::revisitCount)
        .filter(Objects::nonNull).mapToDouble(Long::doubleValue).average();
    Double averageDailyRevisitCount = revisitAverage.isPresent() ? revisitAverage.getAsDouble() : null;

    ActivityPeak activityPeak = summarizeActivityPeak(days);
    PeriodFocusStatistics focus = summarizeFocus(days);

    // 오늘이나 마감 대기 중인 날이 있으면 지표가 비어 있어도 집계 중으로 표시한다.
    boolean hasData = issuedCount != null || averageDailyRevisitCount != null || activityPeak != null
        || focus.totalFocusMs() != null;
    Status status = hasData ? Status.FINALIZED : Status.NO_DATA;
    if (days.stream().anyMatch(day -> day.focus().status() == Status.IN_PROGRESS)) {
      status = Status.IN_PROGRESS;
    }

    // 주·월의 일부만 조회한 구간은 실제로 포함한 날짜를 응답에 표시한다.
    return new StatisticsBucket(days.getFirst().date(), days.getLast().date(), days.size(),
        issuedCount, averageDailyRevisitCount, activityPeak, focus, status);
  }

  private ActivityPeak summarizeActivityPeak(List<DailyStatistics> days) {
    var peaks = days.stream().map(DailyStatistics::activityPeak).filter(Objects::nonNull).toList();
    if (peaks.isEmpty()) {
      return null;
    }

    // 방 수와 동접의 최고치를 각각 고르고, 동률이면 가장 이른 관측 시각을 사용한다.
    ActivityPeak roomPeak = peaks.stream()
        .max(Comparator.comparingInt(ActivityPeak::openRoomCount)
            .thenComparing(ActivityPeak::openRoomAt, Comparator.reverseOrder()))
        .orElseThrow();
    ActivityPeak guestPeak = peaks.stream()
        .max(Comparator.comparingLong(ActivityPeak::connectedGuestCount)
            .thenComparing(ActivityPeak::connectedGuestAt, Comparator.reverseOrder()))
        .orElseThrow();
    return new ActivityPeak(roomPeak.openRoomCount(), roomPeak.openRoomAt(),
        guestPeak.connectedGuestCount(), guestPeak.connectedGuestAt());
  }

  private PeriodFocusStatistics summarizeFocus(List<DailyStatistics> days) {
    // 집중 기록이 있는 날짜를 모아 미수집과 기록된 0명을 구분한다.
    var observed = days.stream().map(DailyStatistics::focus)
        .filter(day -> day.qualifiedGuestCount() != null)
        .toList();
    if (observed.isEmpty()) {
      return new PeriodFocusStatistics(null, null, null, null);
    }

    // 인원은 일평균을 사용하고, 시간 평균은 일별 인원 합계로 나눈다.
    long qualifiedGuestTotal = observed.stream()
        .map(AdminDailyFocusStatisticsResponse::qualifiedGuestCount)
        .reduce(0L, Math::addExact);
    long totalFocusMs = observed.stream().map(AdminDailyFocusStatisticsResponse::totalFocusMs)
        .reduce(0L, Math::addExact);
    double averageDailyQualifiedGuestCount = (double) qualifiedGuestTotal / observed.size();
    Double averageFocusMs = qualifiedGuestTotal == 0 ? null : (double) totalFocusMs / qualifiedGuestTotal;

    // 집계에 사용한 집중 기록 중 가장 최근 DB 반영 시각을 반환한다.
    Instant asOf = observed.stream().map(AdminDailyFocusStatisticsResponse::asOf)
        .max(Comparator.naturalOrder()).orElseThrow();
    return new PeriodFocusStatistics(averageDailyQualifiedGuestCount, totalFocusMs, averageFocusMs, asOf);
  }
}
