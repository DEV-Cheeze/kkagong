package kkagong.be.domain.room.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.UUID;
import kkagong.be.global.room.RoomParticipant.TableProp;

public record RoomTablePropRequest(
    @NotNull UUID participationId,
    @NotNull @PositiveOrZero Long expectedRevision,
    @NotNull TableProp tableProp
) {
}
