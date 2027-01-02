package kkagong.be.domain.notice.service;

import kkagong.be.domain.notice.dto.response.NoticeDetailResponse;
import kkagong.be.domain.notice.dto.response.NoticeListResponse;
import kkagong.be.domain.notice.dto.response.NoticeListResponse.NoticeItem;
import kkagong.be.domain.notice.repository.NoticeRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NoticeQueryService {

  private static final int MAX_PAGE_SIZE = 100;

  private final NoticeRepository notices;

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public NoticeListResponse getNotices(Long guestId, int page, int size) {
    if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (long) page * size > Integer.MAX_VALUE) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 게시된 공지와 전체 페이지 건수를 같은 DB 스냅샷으로 읽는다.
    var result = notices.findPublishedNotices(guestId, PageRequest.of(page, size))
        .map(row -> new NoticeItem(row.getNoticeId(), row.getTitle(), row.getFirstPublishedAt(), row.getLikeCount(),
            guestId == null ? null : row.isLikedByMe(), row.getViewCount(),
            guestId == null ? null : row.isReadByMe()));
    return new NoticeListResponse(result.getContent(), result.getNumber(), result.getSize(), result.getTotalElements(),
        result.getTotalPages(), true);
  }

  @Transactional(readOnly = true)
  public NoticeDetailResponse getNotice(long noticeId, Long guestId) {
    var notice = notices.findPublishedNotice(noticeId, guestId)
        .orElseThrow(() -> new ErrorException(ErrorCode.NOTICE_NOT_FOUND));
    // 비로그인 방문자에게는 공지별 합계와 null인 본인 상태를 반환한다.
    return new NoticeDetailResponse(notice.getNoticeId(), notice.getTitle(), notice.getBody(), notice.getFirstPublishedAt(),
        notice.getLikeCount(), guestId == null ? null : notice.isLikedByMe(), notice.getViewCount(),
        guestId == null ? null : notice.isReadByMe());
  }
}
