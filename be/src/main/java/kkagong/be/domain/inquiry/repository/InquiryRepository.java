package kkagong.be.domain.inquiry.repository;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import kkagong.be.domain.inquiry.entity.Inquiry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InquiryRepository extends JpaRepository<Inquiry, Long> {

  // 게스트 삭제로 연결이 해제되기 전에 문의 번호를 확보한다.
  @Query("SELECT i.inquiryId FROM Inquiry i WHERE i.guest.guestId = :guestId ORDER BY i.inquiryId")
  List<Long> findIdsByGuestId(@Param("guestId") Long guestId);

  // 같은 문의의 동시 배정 요청은 이전 트랜잭션이 끝난 뒤 최신 상태를 읽는다.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT i FROM Inquiry i WHERE i.inquiryId = :inquiryId")
  Optional<Inquiry> findByIdForUpdate(@Param("inquiryId") Long inquiryId);
}
