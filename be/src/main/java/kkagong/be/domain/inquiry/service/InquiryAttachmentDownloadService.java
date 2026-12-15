package kkagong.be.domain.inquiry.service;

import kkagong.be.domain.inquiry.entity.InquiryAttachment;
import kkagong.be.domain.inquiry.repository.InquiryAttachmentRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class InquiryAttachmentDownloadService {

  private final InquiryAttachmentRepository attachmentRepository;
  private final S3InquiryAttachmentStorage attachmentStorage;

  @Transactional(readOnly = true)
  public InquiryAttachment getOwnedAttachment(Long guestId, Long inquiryId, Long attachmentId) {
    // 문의 작성자·문의 ID·첨부 ID가 모두 일치하는 행만 허용한다.
    return attachmentRepository.findOwnedAttachment(guestId, inquiryId, attachmentId)
        .orElseThrow(() -> new ErrorException(ErrorCode.INQUIRY_ATTACHMENT_NOT_FOUND));
  }

  public InputStreamResource openContent(InquiryAttachment attachment) {
    // 권한 조회 트랜잭션이 끝나면 DB에 저장된 객체 키로 비공개 S3의 스트림을 연다.
    return new InputStreamResource(attachmentStorage.openDownload(attachment.getObjectKey()));
  }
}
