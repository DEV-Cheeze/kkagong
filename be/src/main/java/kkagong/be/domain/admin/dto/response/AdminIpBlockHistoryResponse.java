package kkagong.be.domain.admin.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

public record AdminIpBlockHistoryResponse(
    List<AuditItem> audits,
    int page,
    int size,
    long totalElements,
    int totalPages
) {

  public record AuditItem(
      long auditId,
      long blockId,
      long actorOperatorId,
      String actorRole,
      String action,
      String reason,
      Instant createdAt,
      boolean previousBlocked,
      boolean newBlocked,
      @JsonInclude(JsonInclude.Include.ALWAYS) Instant previousExpiresAt,
      Instant newExpiresAt
  ) {
  }
}
