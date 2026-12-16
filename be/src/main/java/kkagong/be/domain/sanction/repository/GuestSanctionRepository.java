package kkagong.be.domain.sanction.repository;

import kkagong.be.domain.sanction.entity.GuestSanction;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GuestSanctionRepository extends JpaRepository<GuestSanction, Long> {
}
