package kkagong.be.domain.admin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.global.entity.BaseEntity;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "operator_account")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OperatorAccount extends BaseEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long operatorId;

  @Column(name = "guest_id", unique = true)
  private Long guestId;

  @Column(name = "login_id", unique = true, columnDefinition = "text")
  private String loginId;

  // 운영 자격 증명이 발급된 계정에는 인코딩한 비밀번호만 보관한다.
  @Column(name = "password_hash", columnDefinition = "text")
  private String passwordHash;

  @Enumerated(EnumType.STRING)
  @Column(name = "role", nullable = false, length = 16)
  private OperatorRole role;

  @Column(name = "enabled", nullable = false)
  private boolean enabled = true;

  @Column(name = "session_version", nullable = false)
  private long sessionVersion;

  private OperatorAccount(Long guestId, String loginId, String passwordHash, OperatorRole role) {
    this.guestId = guestId;
    this.loginId = loginId;
    this.passwordHash = passwordHash;
    this.role = role;
  }

  public static OperatorAccount createInitialAdmin(String loginId, String passwordHash) {
    return new OperatorAccount(null, loginId, passwordHash, OperatorRole.ADMIN);
  }

  public static OperatorAccount createManager(Long guestId) {
    // 권한을 부여한 뒤 운영 콘솔 로그인 정보는 별도 발급 단계에서 채운다.
    return new OperatorAccount(guestId, null, null, OperatorRole.MANAGER);
  }

  public boolean canRegisterManagerCredentials() {
    return role == OperatorRole.MANAGER && enabled && loginId == null && passwordHash == null;
  }

  public void registerManagerCredentials(String loginId, String passwordHash) {
    if (!canRegisterManagerCredentials()) {
      throw new ErrorException(ErrorCode.MANAGER_INVITATION_INVALID);
    }
    // 운영 로그인 ID와 비밀번호 해시를 최초 등록 시 함께 채운다.
    this.loginId = loginId;
    this.passwordHash = passwordHash;
  }

  public void changeManagerAccess(boolean enabled) {
    // 다시 승격하더라도 회수하기 전에 발급한 세션은 사용할 수 없도록 버전을 올린다.
    this.enabled = enabled;
    sessionVersion++;
  }
}
