package kkagong.be.domain.notice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import kkagong.be.domain.notice.enums.NoticeStatus;
import kkagong.be.global.entity.BaseEntity;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "notice")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notice extends BaseEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long noticeId;

  @Column(name = "title", nullable = false, columnDefinition = "text")
  private String title;

  @Column(name = "body", nullable = false, columnDefinition = "text")
  private String body;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 16)
  private NoticeStatus status;

  @Column(name = "first_published_at")
  private Instant firstPublishedAt;

  @Column(name = "view_count", nullable = false)
  private long viewCount;

  public void incrementViewCount() {
    viewCount++;
  }

  @Builder
  public Notice(String title, String body) {
    // 새 공지는 관리자가 게시하기 전까지 초안으로 저장한다.
    this.title = requireText(title);
    this.body = requireText(body);
    this.status = NoticeStatus.DRAFT;
  }

  public void updateContent(String title, String body) {
    if (title == null && body == null) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 두 값을 먼저 검증한 뒤 교체해 생략한 필드와 게시 정보는 유지한다.
    String updatedTitle = title == null ? this.title : requireText(title);
    String updatedBody = body == null ? this.body : requireText(body);
    this.title = updatedTitle;
    this.body = updatedBody;
  }

  public void publish(Instant now) {
    // 최초 게시 요청만 공개 순서의 기준 시각을 설정한다.
    if (firstPublishedAt == null) {
      firstPublishedAt = Objects.requireNonNull(now);
    }
    status = NoticeStatus.PUBLISHED;
  }

  public void unpublish() {
    // 다시 게시할 때 같은 공개 순서를 사용할 수 있도록 최초 게시 시각을 보존한다.
    status = NoticeStatus.DRAFT;
  }

  private static String requireText(String text) {
    if (text == null || text.isBlank()) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    return text.strip();
  }
}
