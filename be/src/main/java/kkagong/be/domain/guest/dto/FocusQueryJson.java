package kkagong.be.domain.guest.dto;

import java.time.Instant;
import java.time.LocalDate;

public record FocusQueryJson(

    Long guestId,
    LocalDate focusDate,
    Long totalMs

) {

}
