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
      Instant createdAt
  ) {
  }

  public record Target(@JsonInclude(JsonInclude.Include.ALWAYS) Long guestId, String nickname) {
  }
}
