package kkagong.be.domain.guest.repository;

import kkagong.be.domain.guest.entity.DailyFocus;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.CrudRepository;

public interface DailyFocusRepository extends JpaRepository<DailyFocus, DailyFocusId> {

}
