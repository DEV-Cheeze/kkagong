package kkagong.be.domain.notice.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

public record NoticeReadResponse(
    long noticeId,
    long viewCount,
    @JsonInclude(JsonInclude.Include.ALWAYS) Boolean readByMe
) {
}
