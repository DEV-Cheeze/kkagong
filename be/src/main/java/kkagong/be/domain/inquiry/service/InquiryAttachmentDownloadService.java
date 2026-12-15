package kkagong.be.domain.inquiry.service;

import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.inquiry.entity.InquiryAttachment;
import kkagong.be.domain.inquiry.repository.InquiryAttachmentRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class InquiryAttachmentDownloadService {

  private final InquiryAttachmentRepository attachmentRepository;

  @Transactional(readOnly = true)
  public InquiryAttachment getOwnedAttachment(Long guestId, Long inquiryId, Long attachmentId) {
    // 문의 작성자·문의 ID·첨부 ID가 모두 일치하는 행만 허용한다.
    return attachmentRepository.findOwnedAttachment(guestId, inquiryId, attachmentId)
        .orElseThrow(() -> new ErrorException(ErrorCode.INQUIRY_ATTACHMENT_NOT_FOUND));
  }

  @Transactional(readOnly = true)
  public InquiryAttachment getOperatorAttachment(Long inquiryId, Long attachmentId, Long operatorId,
      OperatorRole operatorRole) {
    // 문의 자체가 없으면 404를 반환한다.
    var result = attachmentRepository.findAttachmentForOperator(operatorId, inquiryId, attachmentId)
        .orElseThrow(() -> new ErrorException(ErrorCode.INQUIRY_NOT_FOUND));

    // 관리자는 모든 문의에 접근할 수 있고 매니저는 현재 본인이 담당한 문의에만 접근할 수 있다.
    if (operatorRole != OperatorRole.ADMIN && !result.isAssignedToOperator()) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }

    // 열람 권한을 확인한 뒤 해당 문의에서 첨부를 찾지 못하면 404를 반환한다.
    var attachment = result.getAttachment();
    if (attachment == null) {
      throw new ErrorException(ErrorCode.INQUIRY_ATTACHMENT_NOT_FOUND);
    }
    return attachment;
  }
}
