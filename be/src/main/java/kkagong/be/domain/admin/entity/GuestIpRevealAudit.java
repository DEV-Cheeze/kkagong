package kkagong.be.domain.admin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import kkagong.be.domain.admin.enums.OperatorRole;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "guest_ip_reveal_audit")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GuestIpRevealAudit {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "actor_operator_id", nullable = false, updatable = false)
  private Long actorOperatorId;

  @Enumerated(EnumType.STRING)
  @Column(name = "actor_role", nullable = false, updatable = false, length = 16)
  private OperatorRole actorRole;

  @Column(name = "guest_id", nullable = false, updatable = false)
  private Long guestId;

  @Column(name = "reason", nullable = false, updatable = false, columnDefinition = "text")
  private String reason;

  @Column(name = "viewed_at", nullable = false, updatable = false)
  private Instant viewedAt;

  public GuestIpRevealAudit(Long actorOperatorId, OperatorRole actorRole, Long guestId,
      String reason, Instant viewedAt) {
    this.actorOperatorId = actorOperatorId;
    this.actorRole = actorRole;
    this.guestId = guestId;
    this.reason = reason;
    this.viewedAt = viewedAt;
  }
}
