package kkagong.be.domain.admin.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import kkagong.be.domain.admin.dto.response.AdminGuestDetailResponse.DailyFocusItem;
import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse.Assignee;
import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse.Author;
import kkagong.be.domain.inquiry.dto.response.InquiryDetailResponse.AttachmentItem;
import kkagong.be.domain.inquiry.enums.InquiryStatus;

public record AdminInquiryDetailResponse(
    long inquiryId,
    @JsonInclude(JsonInclude.Include.ALWAYS) String title,
    @JsonInclude(JsonInclude.Include.ALWAYS) String body,
    @JsonInclude(JsonInclude.Include.ALWAYS) Author author,
    InquiryStatus status,
    @JsonInclude(JsonInclude.Include.ALWAYS) Assignee assignee,
    Instant createdAt,
    @JsonInclude(JsonInclude.Include.ALWAYS) Instant assignedAt,
    @JsonInclude(JsonInclude.Include.ALWAYS) Instant answeredAt,
    @JsonInclude(JsonInclude.Include.ALWAYS) String answerDraft,
    @JsonInclude(JsonInclude.Include.ALWAYS) String publicAnswer,
    @JsonInclude(JsonInclude.Include.ALWAYS) String internalMemo,
    List<AttachmentItem> attachments,
    @JsonInclude(JsonInclude.Include.ALWAYS) DailyFocusItem dailyFocus
) {
}
