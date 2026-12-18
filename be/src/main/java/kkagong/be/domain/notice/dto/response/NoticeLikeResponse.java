package kkagong.be.domain.notice.dto.response;

public record NoticeLikeResponse(long noticeId, long likeCount, boolean likedByMe) {
}
