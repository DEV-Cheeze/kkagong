package kkagong.be.domain.admin.dto.response;

import java.time.Instant;
import kkagong.be.domain.inquiry.enums.InquiryStatus;

public record AdminInquiryAssignmentResponse(
    Long inquiryId,
    InquiryStatus status,
    Long assigneeOperatorId,
    Instant assignedAt
) {
}
