package kkagong.be.domain.room.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.UUID;
import kkagong.be.global.room.RoomCoffee;

public record RoomCoffeeRequest(
    @NotNull UUID participationId,
    @NotNull @PositiveOrZero @Max(RoomCoffee.FULL_CUP_MS) Long remainingMs,
    @NotNull @PositiveOrZero @Max(RoomCoffee.FULL_CUP_MS) Long drainingMs
) {
}
