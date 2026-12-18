package kkagong.be.domain.admin.service;

import static kkagong.be.domain.admin.service.AdminStatisticsSamplingScheduler.DAILY_STATISTICS_RETENTION_DAYS;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kkagong.be.domain.admin.dto.response.AdminDailyFocusStatisticsResponse;
import kkagong.be.domain.admin.dto.response.AdminDailyFocusStatisticsResponse.Status;
import kkagong.be.domain.admin.repository.CommittedFocusStatisticsRepository;
import kkagong.be.domain.admin.repository.DailyFocusStatisticsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DailyFocusStatisticsService {

  private static final ZoneId SEOUL_ZONE = ZoneId.of("Asia/Seoul");
  private static final long MINIMUM_FOCUS_MS = Duration.ofMinutes(10).toMillis();

  private final DailyFocusStatisticsRepository statistics;
  private final CommittedFocusStatisticsRepository committedFocus;
  private final Clock clock;

  @Transactional(readOnly = true)
  public AdminDailyFocusStatisticsResponse getDailyFocus(LocalDate requestedDate) {
    LocalDate today = LocalDate.ofInstant(clock.instant(), SEOUL_ZONE);
    LocalDate date = requestedDate == null ? today : requestedDate;
    return getDailyFocusByDate(List.of(date), today).get(date);
  }

  Map<LocalDate, AdminDailyFocusStatisticsResponse> getDailyFocusByDate(
      List<LocalDate> dates, LocalDate today) {
    // 보관 범위에 있는 날짜만 조회 대상으로 잡는다.
    LocalDate firstDate = firstRetainedDate(today);
    List<LocalDate> retainedDates = dates.stream()
        .filter(date -> !date.isBefore(firstDate) && !date.isAfter(today))
        .toList();

    // 마감된 과거 날짜는 일별 집계 테이블의 확정값을 사용한다.
    var focusByDate = new HashMap<LocalDate, AdminDailyFocusStatisticsResponse>();
    List<LocalDate> pastDates = retainedDates.stream().filter(today::isAfter).toList();
    for (var total : statistics.findAllById(pastDates)) {
      LocalDate date = total.getStatDate();
      focusByDate.put(date, response(date, total.getQualifiedGuestCount(), total.getTotalFocusMs(),
          total.getAsOf(), Status.FINALIZED));
    }

    // 오늘과 미마감 날짜는 daily_focus의 DB 반영분을 한 번에 집계한다.
    List<LocalDate> openDates = retainedDates.stream()
        .filter(date -> !focusByDate.containsKey(date))
        .toList();
    if (!openDates.isEmpty()) {
      for (var total : committedFocus.summarizeDates(openDates, MINIMUM_FOCUS_MS)) {
        LocalDate date = total.statDate();
        focusByDate.put(date, response(date, total.qualifiedGuestCount(), total.totalFocusMs(),
            total.asOf(), Status.IN_PROGRESS));
      }
    }

    // 미수집 날짜는 지표를 null로 두고, 오늘은 아직 집계 중인 상태를 반환한다.
    for (LocalDate date : dates) {
      focusByDate.computeIfAbsent(date,
          key -> emptyResponse(key, key.equals(today) ? Status.IN_PROGRESS : Status.NO_DATA));
    }
    return focusByDate;
  }

  @Transactional
  public void finalizePastDays(Instant now, LocalDate readyBefore, Set<LocalDate> pendingDates) {
    LocalDate today = LocalDate.ofInstant(now, SEOUL_ZONE);
    LocalDate beforeDate = readyBefore.isBefore(today) ? readyBefore : today;
    LocalDate fromDate = firstRetainedDate(today);
    if (!fromDate.isBefore(beforeDate)) {
      return;
    }

    // 저장 대기와 재시도가 끝난 날짜 중 아직 확정되지 않은 날짜만 집계한다.
    var finalizedDates = new HashSet<>(statistics.findFinalizedDates(fromDate, beforeDate));
    List<LocalDate> dates = fromDate.datesUntil(beforeDate)
        .filter(date -> !pendingDates.contains(date) && !finalizedDates.contains(date))
        .toList();
    if (dates.isEmpty()) {
      return;
    }

    // 관측 기록이 있는 날짜만 보관해 미수집과 실제 0명을 구분한다.
    for (var total : committedFocus.summarizeDates(dates, MINIMUM_FOCUS_MS)) {
      statistics.insertFinalized(total.statDate(), total.qualifiedGuestCount(),
          total.totalFocusMs(), total.asOf(), now);
    }
  }

  private static LocalDate firstRetainedDate(LocalDate today) {
    return today.minusDays(DAILY_STATISTICS_RETENTION_DAYS - 1L);
  }

  private static AdminDailyFocusStatisticsResponse response(LocalDate date, long guests,
      long focusMs, Instant asOf, Status status) {
    Double averageFocusMs = guests == 0 ? null : (double) focusMs / guests;
    return new AdminDailyFocusStatisticsResponse(date, guests, focusMs, averageFocusMs, asOf, status);
  }

  private static AdminDailyFocusStatisticsResponse emptyResponse(LocalDate date, Status status) {
    return new AdminDailyFocusStatisticsResponse(date, null, null, null, null, status);
  }
}
