package kkagong.be.domain.admin.repository;

import kkagong.be.domain.admin.entity.GuestRetentionAudit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GuestRetentionAuditRepository extends JpaRepository<GuestRetentionAudit, Long> {
}
