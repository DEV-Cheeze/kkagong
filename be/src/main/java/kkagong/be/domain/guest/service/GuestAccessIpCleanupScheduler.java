package kkagong.be.domain.guest.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import kkagong.be.domain.guest.repository.GuestLastAccessIpRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile("postgresql")
@RequiredArgsConstructor
public class GuestAccessIpCleanupScheduler {

  private static final Duration IP_RETENTION = Duration.ofDays(30);

  private final GuestLastAccessIpRepository lastAccessIps;
  private final Clock clock;

  @Scheduled(cron = "${kkagong.guest.access-ip-cleanup-cron:0 0 * * * *}", zone = "Asia/Seoul",
      scheduler = "guestAccessIpCleanupTaskScheduler")
  public void deleteExpiredIps() {
    // 실행 시각에서 30일을 빼고 DB의 마이크로초 정밀도에 맞춘다.
    Instant cutoff = clock.instant().minus(IP_RETENTION).truncatedTo(ChronoUnit.MICROS);

    // 게스트 보관 기한과 별도로 IP의 수집 시각만 기준으로 정리한다.
    lastAccessIps.deleteCollectedThrough(cutoff);
  }
}
