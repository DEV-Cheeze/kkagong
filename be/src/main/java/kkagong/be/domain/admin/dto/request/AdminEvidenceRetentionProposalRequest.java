package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotBlank;

public record AdminEvidenceRetentionProposalRequest(
    @NotBlank(message = "자료 보관을 제안하는 사유를 입력해 주세요.")
    String reason
) {
}
