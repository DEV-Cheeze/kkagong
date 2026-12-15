package kkagong.be.domain.inquiry.dto.response;

import java.time.Instant;
import java.util.List;
import kkagong.be.domain.inquiry.enums.InquiryStatus;

public record InquiryListResponse(
    List<InquiryItem> inquiries,
    int page,
    int size,
    long totalElements,
    int totalPages
) {

  public record InquiryItem(long inquiryId, String title, InquiryStatus status, Instant createdAt) {
  }
}
