package kkagong.be.domain.notice.service;

import java.util.List;
import java.util.UUID;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.notice.dto.response.NoticeReadResponse;
import kkagong.be.domain.notice.enums.NoticeStatus;
import kkagong.be.domain.notice.repository.NoticeRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NoticeReadService {

  private final GuestRepository guests;
  private final NoticeRepository notices;

  @Transactional
  public NoticeReadResponse markRead(long noticeId, Long guestId, UUID browserId) {
    // 게스트 삭제와 경합할 때는 좋아요와 같은 순서로 게스트 행을 먼저 확인한다.
    if (guestId != null && guests.lockExistingGuestIds(List.of(guestId)).isEmpty()) {
      throw new ErrorException(ErrorCode.UNAUTHORIZED);
    }

    // 게시 내림·삭제와 같은 공지 행 잠금 안에서 읽음과 조회수를 확정한다.
    var notice = notices.findByIdForUpdate(noticeId)
        .filter(current -> current.getStatus() == NoticeStatus.PUBLISHED)
        .orElseThrow(() -> new ErrorException(ErrorCode.NOTICE_NOT_FOUND));
    if (guestId == null && browserId == null) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    if (notices.insertRead(noticeId, guestId, guestId == null ? browserId : null) == 1) {
      notice.incrementViewCount();
    }
    return new NoticeReadResponse(noticeId, notice.getViewCount(), guestId == null ? null : true);
  }
}
