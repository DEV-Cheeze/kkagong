package kkagong.be.domain.admin.dto.response;

import java.time.Instant;
import kkagong.be.domain.report.enums.ReportResultType;
import kkagong.be.domain.report.enums.ReportStatus;

public record AdminReportResolutionResponse(
    long reportId,
    ReportStatus status,
    ReportResultType resultType,
    String publicResult,
    Instant resolvedAt
) {
}
