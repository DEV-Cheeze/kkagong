package kkagong.be.domain.notice.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

public record NoticeListResponse(
    List<NoticeItem> notices,
    int page,
    int size,
    long totalElements,
    int totalPages,
    boolean liveUpdates
) {

  public record NoticeItem(
      long noticeId,
      String title,
      Instant firstPublishedAt,
      long likeCount,
      @JsonInclude(JsonInclude.Include.ALWAYS) Boolean likedByMe,
      long viewCount,
      @JsonInclude(JsonInclude.Include.ALWAYS) Boolean readByMe
  ) {
  }
}
