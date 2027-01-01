package kkagong.be.domain.notice.event;

import java.time.Instant;

public record NoticePublished(long noticeId, Instant publishedAt) {

  public static final String DESTINATION = "/topic/notices";
}
