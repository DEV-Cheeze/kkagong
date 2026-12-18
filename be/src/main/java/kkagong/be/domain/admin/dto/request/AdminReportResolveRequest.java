package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotNull;
import kkagong.be.domain.report.enums.ReportResultType;

public record AdminReportResolveRequest(
    @NotNull(message = "신고 처리 결과를 선택해 주세요.")
    ReportResultType resultType
) {
}
