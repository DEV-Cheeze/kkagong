package kkagong.be.domain.inquiry.service;

import java.time.Clock;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.Decision;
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
  private final Clock clock;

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
    var result = attachmentRepository.findAttachmentForOperator(operatorId, inquiryId, attachmentId, Decision.APPROVED)
        .orElseThrow(() -> new ErrorException(ErrorCode.INQUIRY_NOT_FOUND));

    // 관리자는 모든 문의에 접근할 수 있고 매니저는 현재 본인이 담당한 문의에만 접근할 수 있다.
    if (operatorRole != OperatorRole.ADMIN && !result.isAssignedToOperator()) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }

    // GET의 S3 스트림과 HEAD의 다운로드 헤더를 만들기 전에 첨부별 승인 기한을 확인한다.
    var attachment = result.getAttachment();
    if (attachment == null || !CaseEvidenceRetention.allowsReadAt(result.isAccountDeleted(), result.getAnsweredAt(),
        result.getApprovedPurgeAt(), clock.instant())) {
      throw new ErrorException(ErrorCode.INQUIRY_ATTACHMENT_NOT_FOUND);
    }
    return attachment;
  }
}
