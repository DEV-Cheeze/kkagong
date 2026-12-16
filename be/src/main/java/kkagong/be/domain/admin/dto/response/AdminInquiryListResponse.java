package kkagong.be.domain.admin.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.inquiry.enums.InquiryStatus;

public record AdminInquiryListResponse(
    List<InquiryItem> inquiries,
    int page,
    int size,
    long totalElements,
    int totalPages
) {

  public record InquiryItem(
      long inquiryId,
      @JsonInclude(JsonInclude.Include.ALWAYS) String title,
      @JsonInclude(JsonInclude.Include.ALWAYS) Author author,
      InquiryStatus status,
      @JsonInclude(JsonInclude.Include.ALWAYS) Assignee assignee,
      Instant createdAt,
      @JsonInclude(JsonInclude.Include.ALWAYS) Instant answeredAt,
      boolean accountDeleted
  ) {
  }

  public record Author(long guestId, String nickname) {
  }

  public record Assignee(long operatorId, OperatorRole role, String displayName) {
  }
}
