package kkagong.be.domain.admin.service;

import kkagong.be.domain.admin.repository.DailyGuestIssuanceRepository;
import kkagong.be.domain.admin.repository.DailyGuestRevisitRepository;
import kkagong.be.domain.guest.event.GuestAccessRecorded;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class GuestStatisticsListener {

  private final DailyGuestIssuanceRepository issuances;
  private final DailyGuestRevisitRepository revisits;

  // 가입·재방문이 커밋된 뒤 별도 트랜잭션에서 해당 날짜의 합계만 갱신한다.
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void onGuestAccessRecorded(GuestAccessRecorded event) {
    switch (event.type()) {
      case ISSUANCE -> issuances.increment(event.statDate());
      case REVISIT -> revisits.increment(event.statDate());
    }
  }
}
