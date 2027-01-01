package kkagong.be.domain.notice.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

public record NoticeDetailResponse(
    long noticeId,
    String title,
    String body,
    Instant firstPublishedAt,
    long likeCount,
    @JsonInclude(JsonInclude.Include.ALWAYS) Boolean likedByMe,
    long viewCount,
    @JsonInclude(JsonInclude.Include.ALWAYS) Boolean readByMe
) {
}
