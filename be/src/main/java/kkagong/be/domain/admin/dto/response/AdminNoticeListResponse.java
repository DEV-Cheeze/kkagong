package kkagong.be.domain.admin.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import kkagong.be.domain.notice.enums.NoticeStatus;

public record AdminNoticeListResponse(
    List<NoticeItem> notices,
    int page,
    int size,
    long totalElements,
    int totalPages
) {

  public record NoticeItem(
      long noticeId,
      String title,
      NoticeStatus status,
      @JsonInclude(JsonInclude.Include.ALWAYS) Instant firstPublishedAt,
      LocalDateTime createdAt,
      LocalDateTime lastModifiedAt
  ) {
  }
}
