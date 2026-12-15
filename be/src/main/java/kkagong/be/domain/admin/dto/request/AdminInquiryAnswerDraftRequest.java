package kkagong.be.domain.admin.dto.request;

import jakarta.validation.constraints.NotNull;

public record AdminInquiryAnswerDraftRequest(
    @NotNull(message = "답변 초안 값을 보내 주세요.")
    String answerDraft
) {
}
