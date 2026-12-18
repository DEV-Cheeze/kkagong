package kkagong.be.domain.admin.dto.response;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import kkagong.be.domain.admin.dto.response.AdminDailyFocusStatisticsResponse.Status;
import kkagong.be.domain.admin.enums.StatisticsUnit;

public record AdminPeriodStatisticsResponse(
    StatisticsUnit unit,
    Instant asOf,
    DateRange current,
    DateRange previous
) {

  public record DateRange(
      LocalDate from,
      LocalDate to,
      long dayCount,
      long cumulativeIssuedCount,
      List<DailyStatistics> days,
      List<StatisticsBucket> buckets
  ) {
  }

  public record DailyStatistics(
      LocalDate date,
      Long issuedCount,
      Long revisitCount,
      ActivityPeak activityPeak,
      AdminDailyFocusStatisticsResponse focus
  ) {
  }

  public record ActivityPeak(
      int openRoomCount,
      Instant openRoomAt,
      long connectedGuestCount,
      Instant connectedGuestAt
  ) {
  }

  public record StatisticsBucket(
      LocalDate from,
      LocalDate to,
      int dayCount,
      Long issuedCount,
      Double averageDailyRevisitCount,
      ActivityPeak activityPeak,
      PeriodFocusStatistics focus,
      Status status
  ) {
  }

  public record PeriodFocusStatistics(
      Double averageDailyQualifiedGuestCount,
      Long totalFocusMs,
      Double averageFocusMs,
      Instant asOf
  ) {
  }
}
