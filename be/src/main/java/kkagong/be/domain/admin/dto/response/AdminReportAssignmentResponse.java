package kkagong.be.domain.admin.dto.response;

import java.time.Instant;
import kkagong.be.domain.report.enums.ReportStatus;

public record AdminReportAssignmentResponse(
    Long reportId,
    ReportStatus status,
    Long assigneeOperatorId,
    Instant assignedAt
) {
}
