package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotNull;

public record AdminInquiryInternalMemoRequest(
    @NotNull(message = "내부 메모 값을 보내 주세요.")
    String internalMemo
) {
}
