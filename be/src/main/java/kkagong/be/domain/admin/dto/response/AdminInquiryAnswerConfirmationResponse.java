package kkagong.be.domain.admin.dto.response;

import java.time.Instant;
import kkagong.be.domain.inquiry.enums.InquiryStatus;

public record AdminInquiryAnswerConfirmationResponse(
    Long inquiryId,
    InquiryStatus status,
    String publicAnswer,
    Instant answeredAt
) {
}
