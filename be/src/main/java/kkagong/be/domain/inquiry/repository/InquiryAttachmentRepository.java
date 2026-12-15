package kkagong.be.domain.inquiry.repository;

import kkagong.be.domain.inquiry.entity.InquiryAttachment;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InquiryAttachmentRepository extends JpaRepository<InquiryAttachment, Long> {
}
