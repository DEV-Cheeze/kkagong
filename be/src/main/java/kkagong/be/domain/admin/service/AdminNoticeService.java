package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import kkagong.be.domain.admin.dto.response.AdminNoticeDetailResponse;
import kkagong.be.domain.admin.dto.response.AdminNoticeListResponse;
import kkagong.be.domain.admin.dto.response.AdminNoticeListResponse.NoticeItem;
import kkagong.be.domain.notice.entity.Notice;
import kkagong.be.domain.notice.enums.NoticeStatus;
import kkagong.be.domain.notice.event.NoticePublished;
import kkagong.be.domain.notice.repository.NoticeRepository;
import kkagong.be.domain.notification.repository.GuestNotificationRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminNoticeService {

  private static final int MAX_PAGE_SIZE = 100;

  private final NoticeRepository notices;
  private final GuestNotificationRepository notifications;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public AdminNoticeListResponse getNotices(NoticeStatus status, int page, int size) {
    if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (long) page * size > Integer.MAX_VALUE) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 초안과 게시 공지를 모두 조회하고, 상태를 지정한 경우에만 목록을 좁힌다.
    var result = notices.findAdminNotices(status, PageRequest.of(page, size))
        .map(row -> new NoticeItem(row.getNoticeId(), row.getTitle(), row.getStatus(), row.getFirstPublishedAt(),
            row.getCreatedAt(), row.getLastModifiedAt()));
    return new AdminNoticeListResponse(result.getContent(), result.getNumber(), result.getSize(),
        result.getTotalElements(), result.getTotalPages());
  }

  @Transactional(readOnly = true)
  public AdminNoticeDetailResponse getNotice(long noticeId) {
    var notice = notices.findById(noticeId).orElseThrow(() -> new ErrorException(ErrorCode.NOTICE_NOT_FOUND));
    return AdminNoticeDetailResponse.from(notice);
  }

  @Transactional
  public AdminNoticeDetailResponse create(String title, String body) {
    // 등록으로는 공지를 공개하지 않고 초안을 반환한다.
    var notice = notices.saveAndFlush(Notice.builder().title(title).body(body).build());
    return AdminNoticeDetailResponse.from(notice);
  }

  @Transactional
  public AdminNoticeDetailResponse update(long noticeId, String title, String body) {
    var notice = lockNotice(noticeId);
    notice.updateContent(title, body);
    // 감사 리스너가 기록한 수정 시각을 응답에 반영한다.
    notices.flush();
    return AdminNoticeDetailResponse.from(notice);
  }

  @Transactional
  public AdminNoticeDetailResponse changeStatus(long noticeId, NoticeStatus status) {
    var notice = lockNotice(noticeId);
    // 최초 게시 시각은 잠금 안에서 한 번만 설정하고, 내림과 재게시가 기존 값을 유지하게 한다.
    switch (status) {
      case PUBLISHED -> {
        boolean newlyPublished = notice.getStatus() != NoticeStatus.PUBLISHED;
        boolean firstPublication = notice.getFirstPublishedAt() == null;
        var publishedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        notice.publish(publishedAt);
        // 공지와 알림을 같이 커밋해 롤백 시 알림도 노출되지 않게 한다.
        if (firstPublication) {
          notifications.saveNoticeBroadcast(noticeId, publishedAt);
        }
        if (newlyPublished) {
          events.publishEvent(new NoticePublished(noticeId, publishedAt));
        }
      }
      case DRAFT -> notice.unpublish();
    }
    notices.flush();
    return AdminNoticeDetailResponse.from(notice);
  }

  @Transactional
  public void delete(long noticeId) {
    // 공지 삭제와 연결된 좋아요의 외래 키 연쇄 삭제를 한 트랜잭션에서 처리한다.
    notices.delete(lockNotice(noticeId));
  }

  private Notice lockNotice(long noticeId) {
    return notices.findByIdForUpdate(noticeId).orElseThrow(() -> new ErrorException(ErrorCode.NOTICE_NOT_FOUND));
  }
}
