package kkagong.be.domain.admin.service;

import static kkagong.be.domain.admin.service.AdminStatisticsSamplingScheduler.DAILY_STATISTICS_RETENTION_DAYS;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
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
    if (date.isBefore(firstRetainedDate(today)) || date.isAfter(today)) {
      return emptyResponse(date, Status.NO_DATA);
    }

    // 지난 날짜에 확정값이 있으면 게스트 원본과 독립된 일별 결과를 읽는다.
    if (date.isBefore(today)) {
      var finalized = statistics.findById(date);
      if (finalized.isPresent()) {
        var total = finalized.get();
        return response(date, total.getQualifiedGuestCount(), total.getTotalFocusMs(),
            total.getAsOf(), Status.FINALIZED);
      }
    }

    // 오늘과 마감 대기 중인 날짜에는 마지막 DB 반영 시각을 기준으로 잠정 집계를 반환한다.
    return committedFocus.summarizeDates(List.of(date), MINIMUM_FOCUS_MS).stream()
        .findFirst()
        .map(total -> response(date, total.qualifiedGuestCount(), total.totalFocusMs(),
            total.asOf(), Status.IN_PROGRESS))
        .orElseGet(() -> emptyResponse(date, date.equals(today) ? Status.IN_PROGRESS : Status.NO_DATA));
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
