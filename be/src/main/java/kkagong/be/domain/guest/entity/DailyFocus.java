package kkagong.be.domain.guest.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDateTime;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

@Entity
@Table(name = "daily_focus")
@EntityListeners(AuditingEntityListener.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DailyFocus {

  @EmbeddedId
  private DailyFocusId id;

  // 게스트 FK와 복합 키의 guestId는 같은 컬럼을 사용한다.
  @MapsId("guestId")
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "guest_id", nullable = false)
  private Guest guest;

  @Column(name = "total_focus_ms", nullable = false)
  private long totalFocusMs;

  @CreatedDate
  @Column(name = "created_at", nullable = false, updatable = false)
  private LocalDateTime createdAt;

  @LastModifiedDate
  @Column(name = "last_modified_at", nullable = false)
  private LocalDateTime lastModifiedAt;


  public DailyFocus(DailyFocusId id, Guest guest, long totalFocusMs) {
    this.id = id;
    this.guest = guest;
    this.totalFocusMs = totalFocusMs;
  }
}
