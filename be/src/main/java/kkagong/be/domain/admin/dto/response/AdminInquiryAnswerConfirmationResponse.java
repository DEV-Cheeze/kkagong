package kkagong.be.domain.admin.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import kkagong.be.domain.inquiry.enums.InquiryStatus;

public record AdminInquiryAnswerConfirmationResponse(
    Long inquiryId,
    InquiryStatus status,
    @JsonInclude(JsonInclude.Include.ALWAYS) String publicAnswer,
    Instant answeredAt
) {
}
