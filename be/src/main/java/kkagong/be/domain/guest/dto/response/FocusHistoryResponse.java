package kkagong.be.domain.guest.dto.response;

import java.time.LocalDate;
import java.util.List;

public record FocusHistoryResponse(
    LocalDate from,
    LocalDate to,
    List<DailyFocus> dailyFocus,
    long previousDayFocusMs,
    long periodTotalMs,
    long dailyAverageMs
) {

  public record DailyFocus(LocalDate date, long focusMs) {
  }
}
