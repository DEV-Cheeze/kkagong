package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record AdminInquiryReassignmentRequest(
    @NotNull(message = "새 담당자를 지정해 주세요.")
    @Positive(message = "새 담당자의 운영자 ID가 올바르지 않습니다.")
    Long assigneeOperatorId,
    @NotBlank(message = "문의 재배정 사유를 입력해 주세요.")
    String reason
) {
}
