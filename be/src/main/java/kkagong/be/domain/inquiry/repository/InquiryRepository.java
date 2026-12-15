package kkagong.be.domain.inquiry.repository;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import kkagong.be.domain.inquiry.entity.Inquiry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InquiryRepository extends JpaRepository<Inquiry, Long> {

  // 같은 문의의 동시 배정 요청은 이전 트랜잭션이 끝난 뒤 최신 상태를 읽는다.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT i FROM Inquiry i WHERE i.inquiryId = :inquiryId")
  Optional<Inquiry> findByIdForUpdate(@Param("inquiryId") Long inquiryId);
}
