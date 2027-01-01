package kkagong.be.domain.room.dto.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.UUID;
import kkagong.be.global.room.RoomSettings;

public record RoomSeatSelectionRequest(
    @NotNull UUID participationId,
    @NotNull @Min(1) @Max(RoomSettings.DEFAULT_SEAT_COUNT) @Digits(integer = 2, fraction = 0) BigDecimal seatNumber
) {
}
