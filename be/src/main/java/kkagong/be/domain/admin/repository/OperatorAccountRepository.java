package kkagong.be.domain.admin.repository;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OperatorAccountRepository extends JpaRepository<OperatorAccount, Long> {

  Optional<OperatorAccount> findByLoginId(String loginId);

  Optional<OperatorAccount> findByGuestId(Long guestId);

  boolean existsByOperatorIdAndRoleAndEnabledTrueAndSessionVersion(
      Long operatorId, OperatorRole role, long sessionVersion);

  boolean existsByRole(OperatorRole role);

  // 배정이 확정될 때까지 새 담당자의 비활성화와 삭제를 같은 운영 계정 행에서 조율한다.
  @Lock(LockModeType.PESSIMISTIC_READ)
  @Query("SELECT o FROM OperatorAccount o WHERE o.operatorId = :operatorId AND o.enabled = true")
  Optional<OperatorAccount> findEnabledByIdForShare(@Param("operatorId") Long operatorId);

  // 동시에 기동해도 완료 시각이 비어 있는 한 행을 한 트랜잭션에서만 갱신한다.
  @Modifying
  @Query(value = """
      UPDATE operator_account_bootstrap
      SET registered_at = CURRENT_TIMESTAMP
      WHERE id = 1 AND registered_at IS NULL
      """, nativeQuery = true)
  int claimInitialAdminRegistration();
}
