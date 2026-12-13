package kkagong.be.domain.admin.dto.response;

import java.time.Instant;

public record AdminRealtimeStatisticsResponse(
    Instant measuredAt,
    long activeGuestCount,
    int openRoomCount,
    Double averageHttpResponseMs
) {
}
