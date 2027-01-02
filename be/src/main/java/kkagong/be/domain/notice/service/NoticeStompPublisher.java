package kkagong.be.domain.notice.service;

import kkagong.be.domain.notice.event.NoticePublished;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class NoticeStompPublisher {

  private final SimpMessagingTemplate messaging;

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onNoticePublished(NoticePublished event) {
    try {
      messaging.convertAndSend(NoticePublished.DESTINATION, event);
    } catch (RuntimeException failure) {
      log.warn("공지 실시간 알림을 전송하지 못했습니다. noticeId={}", event.noticeId(), failure);
    }
  }
}
