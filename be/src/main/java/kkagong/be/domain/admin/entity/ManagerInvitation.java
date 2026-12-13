package kkagong.be.domain.admin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "manager_invitation")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ManagerInvitation {

  @Id
  @Column(name = "operator_id")
  private Long operatorId;

  @Column(name = "issued_by_operator_id", nullable = false)
  private Long issuedByOperatorId;

  @Column(name = "code_hash", nullable = false, unique = true, length = 64)
  private String codeHash;

  @Column(name = "session_version", nullable = false)
  private long sessionVersion;

  @Column(name = "issued_at", nullable = false)
  private Instant issuedAt;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  @Column(name = "consumed_at")
  private Instant consumedAt;

  public ManagerInvitation(Long operatorId, Long issuedByOperatorId, String codeHash,
      long sessionVersion, Instant issuedAt, Instant expiresAt) {
    this.operatorId = operatorId;
    this.issuedByOperatorId = issuedByOperatorId;
    this.codeHash = codeHash;
    this.sessionVersion = sessionVersion;
    this.issuedAt = issuedAt;
    this.expiresAt = expiresAt;
  }

  public void consume(long currentSessionVersion, Instant now) {
    // 권한을 회수했다가 다시 부여해도 이전 버전으로 발급한 초대는 사용할 수 없다.
    if (sessionVersion != currentSessionVersion || consumedAt != null || !expiresAt.isAfter(now)) {
      throw new ErrorException(ErrorCode.MANAGER_INVITATION_INVALID);
    }
    consumedAt = now;
  }
}
