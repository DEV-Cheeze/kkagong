package kkagong.be.domain.guest.service;

import java.time.Clock;
import kkagong.be.domain.guest.repository.GuestLastAccessIpRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile("postgresql")
@RequiredArgsConstructor
public class GuestAccessIpCleanupScheduler {

  private final GuestLastAccessIpRepository lastAccessIps;
  private final Clock clock;

  @Scheduled(cron = "${kkagong.guest.access-ip-cleanup-cron:0 0 * * * *}", zone = "Asia/Seoul",
      scheduler = "guestAccessIpCleanupTaskScheduler")
  public void deleteExpiredIps() {
    // 게스트 보관 기한과 독립적으로 조회와 같은 IP 만료 기준을 적용한다.
    lastAccessIps.deleteExpired(clock.instant());
  }
}
