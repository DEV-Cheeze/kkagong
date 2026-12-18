package kkagong.be.domain.inquiry.service;

import kkagong.be.domain.inquiry.dto.response.InquiryDetailResponse;
import kkagong.be.domain.inquiry.dto.response.InquiryDetailResponse.AttachmentItem;
import kkagong.be.domain.inquiry.dto.response.InquiryListResponse;
import kkagong.be.domain.inquiry.repository.InquiryAttachmentRepository;
import kkagong.be.domain.inquiry.repository.InquiryQueryRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class InquiryQueryService {

  private static final int MAX_PAGE_SIZE = 100;

  private final InquiryQueryRepository inquiryQueries;
  private final InquiryAttachmentRepository attachmentRepository;

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public InquiryListResponse getInquiries(Long guestId, int page, int size) {
    // 요청 페이지와 건수를 검증한 뒤 같은 DB 스냅샷에서 목록과 전체 건수를 읽는다.
    if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    var inquiries = inquiryQueries.findOwnedInquiries(guestId, PageRequest.of(page, size));

    return new InquiryListResponse(inquiries.getContent(), inquiries.getNumber(), inquiries.getSize(),
        inquiries.getTotalElements(), inquiries.getTotalPages());
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public InquiryDetailResponse getInquiry(Long guestId, Long inquiryId) {
    // 본인 소유의 문의를 찾지 못하면 같은 404 응답을 사용한다.
    var inquiry = inquiryQueries.findOwnedInquiry(guestId, inquiryId)
        .orElseThrow(() -> new ErrorException(ErrorCode.INQUIRY_NOT_FOUND));

    // 상세 응답에 사용할 첨부 정보만 등록 순서대로 담는다.
    var attachments = attachmentRepository
        .findAllByInquiry_InquiryIdAndInquiry_Guest_GuestIdOrderByAttachmentOrder(inquiryId, guestId)
        .stream()
        .map(attachment -> new AttachmentItem(attachment.getAttachmentId(), attachment.getOriginalFilename(),
            attachment.getContentType(), attachment.getSizeBytes()))
        .toList();

    return new InquiryDetailResponse(inquiry.inquiryId(), inquiry.title(), inquiry.body(), inquiry.status(),
        inquiry.createdAt(), inquiry.publicAnswer(), inquiry.answeredAt(), attachments);
  }
}
