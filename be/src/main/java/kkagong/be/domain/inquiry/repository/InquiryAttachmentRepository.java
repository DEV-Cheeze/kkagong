package kkagong.be.domain.inquiry.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.Decision;
import kkagong.be.domain.inquiry.entity.InquiryAttachment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InquiryAttachmentRepository extends JpaRepository<InquiryAttachment, Long> {

  // 승인 정보가 없는 파일도 파기 대상으로 판정할 수 있도록 전체 첨부 번호를 조회한다.
  @Query("SELECT a.attachmentId FROM InquiryAttachment a WHERE a.inquiry.inquiryId = :inquiryId ORDER BY a.attachmentOrder")
  List<Long> findIdsByInquiryId(@Param("inquiryId") Long inquiryId);

  // 본인 문의에 연결된 첨부를 접수할 때 지정한 순서로 조회한다.
  List<InquiryAttachment> findAllByInquiry_InquiryIdAndInquiry_Guest_GuestIdOrderByAttachmentOrder(
      Long inquiryId, Long guestId);

  // 문의의 현재 담당자를 확인한 뒤 그 문의에 속한 파일만 제안 대상으로 조회한다.
  Optional<InquiryAttachment> findByInquiry_InquiryIdAndAttachmentId(Long inquiryId, Long attachmentId);

  // 본인 문의에 속하는 첨부인지 한 번의 조회에서 확인한다.
  @Query("""
      SELECT a
      FROM InquiryAttachment a
      WHERE a.attachmentId = :attachmentId
        AND a.inquiry.inquiryId = :inquiryId
        AND a.inquiry.guest.guestId = :guestId
        AND a.purgeStartedAt IS NULL
      """)
  Optional<InquiryAttachment> findOwnedAttachment(@Param("guestId") Long guestId, @Param("inquiryId") Long inquiryId,
      @Param("attachmentId") Long attachmentId);

  // 현재 담당자·삭제 여부·첨부별 승인 기한을 확인한다. 첨부가 일치하지 않아도 문의 행은 반환한다.
  @Query("""
      SELECT CASE WHEN assignee.operatorId = :operatorId THEN TRUE ELSE FALSE END AS assignedToOperator,
          CASE WHEN i.guest IS NULL THEN TRUE ELSE FALSE END AS accountDeleted,
          i.answeredAt AS answeredAt, attachment AS attachment, retention.purgeAt AS approvedPurgeAt
      FROM Inquiry i
      LEFT JOIN i.assignee assignee
      LEFT JOIN InquiryAttachment attachment ON attachment.inquiry = i AND attachment.attachmentId = :attachmentId
        AND attachment.purgeStartedAt IS NULL
      LEFT JOIN CaseEvidenceRetention retention
        ON retention.inquiryAttachment = attachment AND retention.decision = :decision
      WHERE i.inquiryId = :inquiryId
      """)
  Optional<OperatorAttachmentRow> findAttachmentForOperator(@Param("operatorId") Long operatorId,
      @Param("inquiryId") Long inquiryId, @Param("attachmentId") Long attachmentId, @Param("decision") Decision decision);

  interface OperatorAttachmentRow {
    boolean isAssignedToOperator();

    boolean isAccountDeleted();

    Instant getAnsweredAt();

    InquiryAttachment getAttachment();

    Instant getApprovedPurgeAt();
  }
}
