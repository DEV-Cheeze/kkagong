package kkagong.be.domain.notice.service;

import java.util.List;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.notice.dto.response.NoticeLikeResponse;
import kkagong.be.domain.notice.enums.NoticeStatus;
import kkagong.be.domain.notice.repository.NoticeLikeRepository;
import kkagong.be.domain.notice.repository.NoticeRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NoticeLikeService {

  private final GuestRepository guests;
  private final NoticeRepository notices;
  private final NoticeLikeRepository likes;

  @Transactional
  public NoticeLikeResponse setLike(long noticeId, long guestId, boolean liked) {
    // 인증 이후 게스트가 삭제됐는지 확인하고, 좋아요를 반영하는 동안 게스트 삭제를 막는다.
    if (guests.lockExistingGuestIds(List.of(guestId)).isEmpty()) {
      throw new ErrorException(ErrorCode.UNAUTHORIZED);
    }

    // 관리자 게시 내림·삭제와 같은 공지 행 잠금 안에서 게시 상태를 확인한다.
    notices.findByIdForUpdate(noticeId)
        .filter(notice -> notice.getStatus() == NoticeStatus.PUBLISHED)
        .orElseThrow(() -> new ErrorException(ErrorCode.NOTICE_NOT_FOUND));

    // 좋아요를 원하는 상태로 맞추고 같은 트랜잭션에서 공지의 전체 좋아요 수를 센다.
    if (liked) {
      likes.addLike(noticeId, guestId);
    } else {
      likes.removeLike(noticeId, guestId);
    }
    return new NoticeLikeResponse(noticeId, likes.countByIdNoticeId(noticeId), liked);
  }
}
