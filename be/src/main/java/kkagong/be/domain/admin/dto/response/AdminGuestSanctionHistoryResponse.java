package kkagong.be.domain.admin.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.sanction.entity.GuestSanctionAudit.Action;
import kkagong.be.domain.sanction.enums.GuestSanctionType;

public record AdminGuestSanctionHistoryResponse(
    List<AuditItem> audits,
    int page,
    int size,
    long totalElements,
    int totalPages
) {

  public record AuditItem(
      long auditId,
      long sanctionId,
      @JsonInclude(JsonInclude.Include.ALWAYS) Long guestId,
      @JsonInclude(JsonInclude.Include.ALWAYS) Long reportId,
      GuestSanctionType type,
      Action action,
      long actorOperatorId,
      OperatorRole actorRole,
      String reason,
      Instant createdAt,
      Instant appliedAt,
      @JsonInclude(JsonInclude.Include.ALWAYS) Instant expiresAt
  ) {
  }
}
