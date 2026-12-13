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
import kkagong.be.domain.admin.enums.GuestRole;
import kkagong.be.domain.admin.enums.OperatorRole;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "operator_role_audit")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OperatorRoleAudit {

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

  @Enumerated(EnumType.STRING)
  @Column(name = "previous_role", nullable = false, updatable = false, length = 16)
  private GuestRole previousRole;

  @Enumerated(EnumType.STRING)
  @Column(name = "new_role", nullable = false, updatable = false, length = 16)
  private GuestRole newRole;

  @Column(name = "reason", nullable = false, updatable = false, columnDefinition = "text")
  private String reason;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  public OperatorRoleAudit(Long actorOperatorId, OperatorRole actorRole, Long guestId,
      GuestRole previousRole, GuestRole newRole, String reason, Instant createdAt) {
    this.actorOperatorId = actorOperatorId;
    this.actorRole = actorRole;
    this.guestId = guestId;
    this.previousRole = previousRole;
    this.newRole = newRole;
    this.reason = reason;
    this.createdAt = createdAt;
  }
}
