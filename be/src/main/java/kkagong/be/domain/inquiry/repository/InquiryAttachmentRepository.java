package kkagong.be.domain.inquiry.repository;

import java.util.List;
import kkagong.be.domain.inquiry.entity.InquiryAttachment;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InquiryAttachmentRepository extends JpaRepository<InquiryAttachment, Long> {

  // 본인 문의에 연결된 첨부를 접수할 때 지정한 순서로 조회한다.
  List<InquiryAttachment> findAllByInquiry_InquiryIdAndInquiry_Guest_GuestIdOrderByAttachmentOrder(
      Long inquiryId, Long guestId);
}
