package kkagong.be.domain.admin.dto.response;

import java.time.Instant;
import java.time.LocalDate;

public record AdminDailyFocusStatisticsResponse(
    LocalDate focusDate,
    Long qualifiedGuestCount,
    Long totalFocusMs,
    Double averageFocusMs,
    Instant asOf,
    Status status
) {

  public enum Status {
    IN_PROGRESS,
    FINALIZED,
    NO_DATA
  }
}
