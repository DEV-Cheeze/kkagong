package kkagong.be.domain.report.entity;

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
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "report_attachment", uniqueConstraints = @UniqueConstraint(
    name = "report_attachment_order_unique", columnNames = {"report_id", "attachment_order"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReportAttachment {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long attachmentId;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "report_id", nullable = false, updatable = false)
  private Report report;

  // 저장 객체 키와 첨부 메타데이터를 사용해 증거 파일을 조회한다.
  @Column(name = "object_key", nullable = false, unique = true, updatable = false, columnDefinition = "text")
  private String objectKey;

  @Column(name = "original_filename", nullable = false, updatable = false, columnDefinition = "text")
  private String originalFilename;

  @Column(name = "content_type", nullable = false, updatable = false, columnDefinition = "text")
  private String contentType;

  @Column(name = "size_bytes", nullable = false, updatable = false)
  private long sizeBytes;

  @Column(name = "attachment_order", nullable = false, updatable = false)
  private int attachmentOrder;

  @Builder
  public ReportAttachment(Report report, String objectKey, String originalFilename, String contentType,
      long sizeBytes, int attachmentOrder) {
    this.report = Objects.requireNonNull(report);
    this.objectKey = Objects.requireNonNull(objectKey);
    this.originalFilename = Objects.requireNonNull(originalFilename);
    this.contentType = Objects.requireNonNull(contentType);
    this.sizeBytes = sizeBytes;
    this.attachmentOrder = attachmentOrder;
  }
}
