package kkagong.be.domain.sanction.entity;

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
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "guest_sanction_audit")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GuestSanctionAudit {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "sanction_id", nullable = false, updatable = false)
  private GuestSanction sanction;

  // 운영 계정이 삭제되거나 역할이 바뀌어도 조치 당시의 운영자 ID와 역할을 조회할 수 있다.
  @Column(name = "actor_operator_id", nullable = false, updatable = false)
  private Long actorOperatorId;

  @Enumerated(EnumType.STRING)
  @Column(name = "actor_role", nullable = false, updatable = false, length = 16)
  private OperatorRole actorRole;

  @Enumerated(EnumType.STRING)
  @Column(name = "action", nullable = false, updatable = false, length = 16)
  private Action action;

  @Column(name = "reason", nullable = false, updatable = false, columnDefinition = "text")
  private String reason;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  // 감사 보관 기한은 V30에서 생성한 값이며 제재 자체의 만료 시각과 독립적이다.
  @Column(name = "expires_at", insertable = false, updatable = false)
  private Instant expiresAt;

  public GuestSanctionAudit(GuestSanction sanction, Long actorOperatorId, OperatorRole actorRole, Action action,
      String reason, Instant createdAt) {
    // 모든 적용·해제 이력에는 운영자가 입력한 사유가 필요하다.
    if (reason == null || reason.isBlank()) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    this.sanction = Objects.requireNonNull(sanction);
    this.actorOperatorId = Objects.requireNonNull(actorOperatorId);
    this.actorRole = Objects.requireNonNull(actorRole);
    this.action = Objects.requireNonNull(action);
    this.reason = reason.strip();
    this.createdAt = Objects.requireNonNull(createdAt);
  }

  public enum Action {
    APPLY,
    RELEASE
  }
}
