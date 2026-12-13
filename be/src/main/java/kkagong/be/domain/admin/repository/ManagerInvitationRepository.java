package kkagong.be.domain.admin.repository;

import java.util.Optional;
import kkagong.be.domain.admin.entity.ManagerInvitation;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ManagerInvitationRepository extends JpaRepository<ManagerInvitation, Long> {

  Optional<ManagerInvitation> findByOperatorIdAndCodeHash(Long operatorId, String codeHash);
}
