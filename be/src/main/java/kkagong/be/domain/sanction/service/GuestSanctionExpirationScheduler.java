package kkagong.be.domain.sanction.service;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import kkagong.be.domain.sanction.repository.GuestSanctionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@Profile("postgresql")
@RequiredArgsConstructor
public class GuestSanctionExpirationScheduler {

  private static final PageRequest BATCH = PageRequest.of(0, 100);

  private final GuestSanctionRepository sanctions;
  private final GuestSanctionReleaseNotifier releaseNotifier;
  private final Clock clock;

  @Scheduled(fixedDelayString = "${kkagong.sanction.expiration-notification-interval-ms:60000}",
      initialDelayString = "${kkagong.sanction.expiration-notification-interval-ms:60000}",
      scheduler = "guestSanctionExpirationTaskScheduler")
  public void notifyExpiredRestrictions() {
    // 커밋 직후 판정이 중단된 수동 해제는 다음 배치에서 이어 처리한다.
    for (long guestId : sanctions.findGuestIdsWithPendingManualReleases(BATCH)) {
      try {
        releaseNotifier.processPendingManualReleases(guestId);
      } catch (RuntimeException failure) {
        log.warn("수동 제재 해제 알림 판정 실패. guestId={}", guestId, failure);
      }
    }
    var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    for (var expiration : sanctions.findDueExpirations(now, BATCH)) {
      // 게스트·만료 시각별로 커밋한다. 판정 실패는 다음 배치 대상에 남긴다.
      try {
        releaseNotifier.processExpiration(expiration.getGuestId(), expiration.getExpiresAt());
      } catch (RuntimeException failure) {
        log.warn("제재 만료 알림 판정 실패. guestId={}, expiresAt={}",
            expiration.getGuestId(), expiration.getExpiresAt(), failure);
      }
    }
  }
}
