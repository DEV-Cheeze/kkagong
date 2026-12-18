package kkagong.be.domain.inquiry.service;

import java.time.Clock;
import java.util.List;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.inquiry.dto.response.InquiryCreateResponse;
import kkagong.be.domain.inquiry.entity.Inquiry;
import kkagong.be.domain.inquiry.entity.InquiryAttachment;
import kkagong.be.domain.inquiry.repository.InquiryAttachmentRepository;
import kkagong.be.domain.inquiry.repository.InquiryRepository;
import kkagong.be.domain.notification.enums.GuestNotificationType;
import kkagong.be.domain.notification.event.GuestNotificationRequested;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class InquiryWriter {

  private final GuestRepository guestRepository;
  private final InquiryRepository inquiryRepository;
  private final InquiryAttachmentRepository attachmentRepository;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public InquiryCreateResponse save(Inquiry inquiry, List<InquiryAttachment> attachments) {
    // 업로드 중 게스트가 삭제됐는지 확인하고, 저장이 끝날 때까지 같은 행의 삭제를 막는다.
    long guestId = inquiry.getGuest().getGuestId();
    guestRepository.lockGuestForUpdate(guestId)
        .orElseThrow(() -> new ErrorException(ErrorCode.UNAUTHORIZED));

    // 문의와 첨부 정보를 한 트랜잭션에 기록한다.
    Inquiry savedInquiry = inquiryRepository.save(inquiry);
    if (!attachments.isEmpty()) {
      attachmentRepository.saveAll(attachments);
    }
    // 문의와 첨부가 모두 커밋되면 문의자에게 접수 알림을 저장한다.
    events.publishEvent(new GuestNotificationRequested(guestId,
        GuestNotificationType.INQUIRY_RECEIVED, savedInquiry.getInquiryId(), clock.instant()));
    return new InquiryCreateResponse(savedInquiry.getInquiryId(), savedInquiry.getStatus());
  }
}
