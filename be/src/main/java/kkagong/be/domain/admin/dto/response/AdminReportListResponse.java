package kkagong.be.domain.admin.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import kkagong.be.domain.report.enums.ReportStatus;
import kkagong.be.domain.report.enums.ReportType;

public record AdminReportListResponse(
    List<ReportItem> reports,
    int page,
    int size,
    long totalElements,
    int totalPages
) {

  public record ReportItem(
      long reportId,
      Target target,
      ReportType type,
      ReportStatus status,
      @JsonInclude(JsonInclude.Include.ALWAYS) Long assigneeOperatorId,
      Instant createdAt,
      @JsonInclude(JsonInclude.Include.ALWAYS) Instant resolvedAt,
      boolean accountDeleted
  ) {
  }

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Target(Long guestId, String nickname) {
  }
}
