package kkagong.be.domain.guest.repository;

import java.util.Optional;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.entity.GuestSession;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GuestSessionRepository extends JpaRepository<GuestSession, Long> {

  Optional<GuestSession> findByGuestAndTokenHash(Guest guest, String tokenHash);
}
