package kkagong.be.domain.sanction.repository;

import kkagong.be.domain.sanction.entity.GuestSanctionAudit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GuestSanctionAuditRepository extends JpaRepository<GuestSanctionAudit, Long> {
}
