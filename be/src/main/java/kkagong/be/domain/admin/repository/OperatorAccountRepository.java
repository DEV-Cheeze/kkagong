package kkagong.be.domain.admin.repository;

import java.util.Optional;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface OperatorAccountRepository extends JpaRepository<OperatorAccount, Long> {

  Optional<OperatorAccount> findByLoginId(String loginId);

  Optional<OperatorAccount> findByGuestId(Long guestId);

  boolean existsByOperatorIdAndRoleAndEnabledTrueAndSessionVersion(
      Long operatorId, OperatorRole role, long sessionVersion);

  boolean existsByRole(OperatorRole role);

  // 동시에 기동해도 완료 시각이 비어 있는 한 행을 한 트랜잭션에서만 갱신한다.
  @Modifying
  @Query(value = """
      UPDATE operator_account_bootstrap
      SET registered_at = CURRENT_TIMESTAMP
      WHERE id = 1 AND registered_at IS NULL
      """, nativeQuery = true)
  int claimInitialAdminRegistration();
}
