package kkagong.be.domain.notice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.Objects;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.notice.entity.id.NoticeLikeId;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

@Entity
@Table(name = "notice_like")
@EntityListeners(AuditingEntityListener.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class NoticeLike {

  @EmbeddedId
  private NoticeLikeId id;

  // 두 외래 키를 좋아요 식별자로 사용해 공지별 게스트 한 명당 한 건만 저장한다.
  @MapsId("noticeId")
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "notice_id", nullable = false, updatable = false)
  private Notice notice;

  @MapsId("guestId")
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "guest_id", nullable = false, updatable = false)
  private Guest guest;

  @CreatedDate
  @Column(name = "created_at", nullable = false, updatable = false)
  private LocalDateTime createdAt;

  public NoticeLike(Notice notice, Guest guest) {
    this.notice = Objects.requireNonNull(notice);
    this.guest = Objects.requireNonNull(guest);
    this.id = new NoticeLikeId(Objects.requireNonNull(this.notice.getNoticeId()),
        Objects.requireNonNull(this.guest.getGuestId()));
  }
}
