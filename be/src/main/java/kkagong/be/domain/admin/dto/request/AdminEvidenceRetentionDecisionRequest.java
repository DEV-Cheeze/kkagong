package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.Decision;

public record AdminEvidenceRetentionDecisionRequest(
    @NotNull(message = "보관 승인 또는 반려를 선택해 주세요.")
    Decision decision,
    @NotBlank(message = "보관 승인 또는 반려 사유를 입력해 주세요.")
    String reason
) {
}
