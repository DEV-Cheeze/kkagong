package kkagong.be.domain.admin.dto.response;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import kkagong.be.domain.admin.enums.StatisticsUnit;

public record AdminPeriodStatisticsResponse(
    StatisticsUnit unit,
    DateRange current,
    DateRange previous
) {

  public record DateRange(LocalDate from, LocalDate to, long dayCount, List<DailyStatistics> days) {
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
}
