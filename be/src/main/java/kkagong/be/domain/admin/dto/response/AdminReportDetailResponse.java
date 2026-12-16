package kkagong.be.domain.admin.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import kkagong.be.domain.report.enums.ReportResultType;
import kkagong.be.domain.report.enums.ReportStatus;
import kkagong.be.domain.report.enums.ReportType;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record AdminReportDetailResponse(
    long reportId,
    ReportType type,
    ReportStatus status,
    Instant createdAt,
    Long assigneeOperatorId,
    Instant assignedAt,
    String description,
    Incident incident,
    CurrentTarget currentTarget,
    String internalReview,
    ReportResultType resultType,
    String publicResult,
    Instant resolvedAt
) {

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Incident(Instant occurredAt, Long roomId, String targetNickname, String publicTaskTitle) {
  }

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record CurrentTarget(long guestId, Long roomId, String nickname, String publicTaskTitle) {
  }
}
