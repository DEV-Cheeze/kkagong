package kkagong.be.domain.inquiry.repository;

import java.util.List;
import java.util.Optional;
import kkagong.be.domain.inquiry.entity.InquiryAttachment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InquiryAttachmentRepository extends JpaRepository<InquiryAttachment, Long> {

  // 본인 문의에 연결된 첨부를 접수할 때 지정한 순서로 조회한다.
  List<InquiryAttachment> findAllByInquiry_InquiryIdAndInquiry_Guest_GuestIdOrderByAttachmentOrder(
      Long inquiryId, Long guestId);

  // 본인 문의에 속하는 첨부인지 한 번의 조회에서 확인한다.
  @Query("""
      SELECT a
      FROM InquiryAttachment a
      WHERE a.attachmentId = :attachmentId
        AND a.inquiry.inquiryId = :inquiryId
        AND a.inquiry.guest.guestId = :guestId
      """)
  Optional<InquiryAttachment> findOwnedAttachment(@Param("guestId") Long guestId, @Param("inquiryId") Long inquiryId,
      @Param("attachmentId") Long attachmentId);
}
