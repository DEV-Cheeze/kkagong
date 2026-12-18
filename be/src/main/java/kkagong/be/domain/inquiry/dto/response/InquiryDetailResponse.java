package kkagong.be.domain.inquiry.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import kkagong.be.domain.inquiry.enums.InquiryStatus;

public record InquiryDetailResponse(
    long inquiryId,
    String title,
    String body,
    InquiryStatus status,
    Instant createdAt,
    @JsonInclude(JsonInclude.Include.ALWAYS) String publicAnswer,
    @JsonInclude(JsonInclude.Include.ALWAYS) Instant answeredAt,
    List<AttachmentItem> attachments
) {

  public record AttachmentItem(long attachmentId, String originalFilename, String contentType, long sizeBytes) {
  }
}
