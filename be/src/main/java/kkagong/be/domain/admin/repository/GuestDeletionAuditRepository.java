package kkagong.be.domain.admin.repository;

import kkagong.be.domain.admin.entity.GuestDeletionAudit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GuestDeletionAuditRepository extends JpaRepository<GuestDeletionAudit, Long> {
}
