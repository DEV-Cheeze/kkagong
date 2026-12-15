package kkagong.be.domain.report.dto.response;

import kkagong.be.domain.report.enums.ReportStatus;

public record ReportCreateResponse(Long reportId, ReportStatus status) {
}
