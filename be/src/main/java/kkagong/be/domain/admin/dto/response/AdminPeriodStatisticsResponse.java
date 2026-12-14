package kkagong.be.domain.admin.dto.response;

import java.time.LocalDate;
import kkagong.be.domain.admin.enums.StatisticsUnit;

public record AdminPeriodStatisticsResponse(
    StatisticsUnit unit,
    DateRange current,
    DateRange previous
) {

  public record DateRange(LocalDate from, LocalDate to, long dayCount) {
  }
}
