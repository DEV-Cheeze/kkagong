package kkagong.be.domain.admin.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.time.LocalDateTime;
import kkagong.be.domain.notice.entity.Notice;
import kkagong.be.domain.notice.enums.NoticeStatus;

public record AdminNoticeDetailResponse(
    long noticeId,
    String title,
    String body,
    NoticeStatus status,
    @JsonInclude(JsonInclude.Include.ALWAYS) Instant firstPublishedAt,
    LocalDateTime createdAt,
    LocalDateTime lastModifiedAt
) {

  public static AdminNoticeDetailResponse from(Notice notice) {
    return new AdminNoticeDetailResponse(notice.getNoticeId(), notice.getTitle(), notice.getBody(), notice.getStatus(),
        notice.getFirstPublishedAt(), notice.getCreated_at(), notice.getLastModified_at());
  }
}
