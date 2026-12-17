package kkagong.be.domain.guest.dto.response;

import java.time.Instant;
import java.time.LocalDate;

public record FocusSummaryResponse(
    LocalDate focusDate,
    long todayFocusMs,
    long visitFocusMs,
    boolean todayFocusMayBeIncomplete,
    Instant visitStartedAt
) {
}
