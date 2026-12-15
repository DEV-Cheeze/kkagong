package kkagong.be.domain.admin.dto.response;

import java.time.Instant;

public record AdminIpBlockResponse(
    long blockId,
    String ipAddress,
    Instant startedAt,
    Instant expiresAt,
    Instant releasedAt
) {
}
