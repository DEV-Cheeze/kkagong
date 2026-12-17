package kkagong.be.domain.todo.dto.response;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

public record TodoCompletionCalendarResponse(YearMonth month, List<Day> days) {

  public record Day(LocalDate date, long completedCount) {
  }
}
