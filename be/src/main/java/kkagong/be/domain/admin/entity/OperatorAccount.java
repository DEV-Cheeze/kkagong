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

  @Column(name = "login_id", nullable = false, unique = true, columnDefinition = "text")
  private String loginId;

  // 배포 시 받은 비밀번호는 인코딩한 결과만 계정에 보관한다.
  @Column(name = "password_hash", nullable = false, columnDefinition = "text")
  private String passwordHash;

  @Enumerated(EnumType.STRING)
  @Column(name = "role", nullable = false, length = 16)
  private OperatorRole role;

  private OperatorAccount(String loginId, String passwordHash, OperatorRole role) {
    this.loginId = loginId;
    this.passwordHash = passwordHash;
    this.role = role;
  }

  public static OperatorAccount createInitialAdmin(String loginId, String passwordHash) {
    return new OperatorAccount(loginId, passwordHash, OperatorRole.ADMIN);
  }
}
