package kkagong.be.domain.notification.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.notification.enums.GuestNotificationType;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "guest_notification")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GuestNotification {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  // 게스트가 삭제되면 같은 트랜잭션에서 수신자의 알림도 삭제된다.
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "guest_id", nullable = false, updatable = false)
  private Guest guest;

  @Enumerated(EnumType.STRING)
  @Column(name = "type", nullable = false, updatable = false, length = 32)
  private GuestNotificationType type;

  // 원본 본문은 복사하지 않고, 유형과 원본 ID로 어떤 이벤트에서 생성됐는지 식별한다.
  @Column(name = "source_id", nullable = false, updatable = false)
  private long sourceId;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "read_at")
  private Instant readAt;

  // V32에서 생성 시각을 기준으로 계산하므로 애플리케이션에서 쓰지 않는다.
  @Column(name = "expires_at", insertable = false, updatable = false)
  private Instant expiresAt;

  public GuestNotification(Guest guest, GuestNotificationType type, long sourceId, Instant createdAt) {
    this.guest = Objects.requireNonNull(guest);
    this.type = Objects.requireNonNull(type);
    this.sourceId = sourceId;
    this.createdAt = Objects.requireNonNull(createdAt);
  }
}
