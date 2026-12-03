package kkagong.be.domain.guest.dto;

import kkagong.be.domain.guest.entity.id.DailyFocusId;

public record DailyFocusSaveSnapshot(
    DailyFocusId id,
    FocusQueryJson queryRow,
    long oldUnpersistedMs

) {

}
