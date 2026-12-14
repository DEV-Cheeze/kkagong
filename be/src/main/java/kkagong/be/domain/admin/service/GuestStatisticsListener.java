package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import kkagong.be.domain.admin.repository.DailyGuestIssuanceRepository;
import kkagong.be.domain.admin.repository.DailyGuestRevisitRepository;
import kkagong.be.domain.guest.event.GuestAccessRecorded;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class GuestStatisticsListener {

  private static final ZoneId SEOUL_ZONE = ZoneId.of("Asia/Seoul");

  private final DailyGuestIssuanceRepository issuances;
  private final DailyGuestRevisitRepository revisits;
  private final Clock clock;

  // 가입은 커밋 직후의 서울 날짜를 사용하고 재방문은 실제 접속일을 사용한다.
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onGuestAccessRecorded(GuestAccessRecorded event) {
    switch (event) {
      case GuestAccessRecorded.Issuance issuance ->
          issuances.increment(LocalDate.ofInstant(clock.instant(), SEOUL_ZONE));
      case GuestAccessRecorded.Revisit revisit -> revisits.increment(revisit.statDate());
    }
  }
}
