package kkagong.be.domain.inquiry.dto.response;

import kkagong.be.domain.inquiry.enums.InquiryStatus;

public record InquiryCreateResponse(Long inquiryId, InquiryStatus status) {
}
