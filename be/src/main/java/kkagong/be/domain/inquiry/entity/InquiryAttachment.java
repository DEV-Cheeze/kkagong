package kkagong.be.domain.inquiry.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "inquiry_attachment", uniqueConstraints = @UniqueConstraint(
    name = "inquiry_attachment_order_unique", columnNames = {"inquiry_id", "attachment_order"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InquiryAttachment {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long attachmentId;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "inquiry_id", nullable = false, updatable = false)
  private Inquiry inquiry;

  // 백엔드가 생성한 비공개 S3 객체 키로 파일을 조회한다.
  @Column(name = "object_key", nullable = false, unique = true, updatable = false, columnDefinition = "text")
  private String objectKey;

  @Column(name = "original_filename", nullable = false, updatable = false, columnDefinition = "text")
  private String originalFilename;

  @Column(name = "content_type", nullable = false, updatable = false, length = 16)
  private String contentType;

  @Column(name = "size_bytes", nullable = false, updatable = false)
  private long sizeBytes;

  // 문의 안에서 첨부 순서를 정하고 최대 세 개의 첨부를 구분한다.
  @Column(name = "attachment_order", nullable = false, updatable = false)
  private int attachmentOrder;

  // S3 호출 전에 기록해 재시도 중에도 이 첨부가 다시 승인되거나 열리지 않도록 한다.
  @Column(name = "purge_started_at")
  private Instant purgeStartedAt;

  @Builder
  public InquiryAttachment(Inquiry inquiry, String objectKey, String originalFilename, String contentType,
      long sizeBytes, int attachmentOrder) {
    // 문의와 업로드 단계에서 확인한 파일 정보를 한 행에 연결한다.
    this.inquiry = Objects.requireNonNull(inquiry);
    this.objectKey = objectKey;
    this.originalFilename = originalFilename;
    this.contentType = contentType;
    this.sizeBytes = sizeBytes;
    this.attachmentOrder = attachmentOrder;
  }

  public void startPurge(Instant now) {
    if (purgeStartedAt == null) {
      purgeStartedAt = now;
    }
  }
}
