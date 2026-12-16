package kkagong.be.domain.admin.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import kkagong.be.domain.report.enums.ReportResultType;
import kkagong.be.domain.report.enums.ReportStatus;

public record AdminReportResolutionResponse(
    long reportId,
    ReportStatus status,
    ReportResultType resultType,
    @JsonInclude(JsonInclude.Include.ALWAYS) String publicResult,
    Instant resolvedAt
) {
}
