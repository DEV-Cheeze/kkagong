package kkagong.be.domain.guest.service;

import java.time.LocalDateTime;
import java.util.List;
import kkagong.be.domain.guest.repository.GuestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class GuestExpirationScheduler {

  private static final int BATCH_SIZE = 100;
  private static final PageRequest BATCH_LIMIT = PageRequest.of(0, BATCH_SIZE);

  private final GuestRepository guestRepository;
  private final GuestDeletionService guestDeletionService;

  @Scheduled(cron = "${kkagong.guest.expiration-cleanup-cron:0 0 * * * *}",
      scheduler = "guestExpirationTaskScheduler")
  public void deleteExpiredGuests() {
    // 실행을 시작한 시각으로 이번 작업의 만료 후보를 정한다.
    LocalDateTime cutoff = LocalDateTime.now();
    long lastGuestId = 0L;

    while (true) {
      // 처리 중 행이 삭제되므로 마지막 조회 ID 다음부터 읽어 후보를 건너뛰지 않게 한다.
      List<Long> guestIds = guestRepository.findExpiredGuestIds(cutoff, lastGuestId, BATCH_LIMIT);
      for (Long guestId : guestIds) {
        try {
          // 게스트별 트랜잭션에서 행을 잠근 뒤 만료 여부를 다시 확인한다.
          guestDeletionService.deleteExpiredGuest(guestId);
        } catch (RuntimeException exception) {
          // 실패한 행은 다음 실행에서 다시 조회되므로 나머지 후보 처리를 이어 간다.
          log.warn("만료 게스트 삭제 실패 guestId={}", guestId, exception);
        }
      }

      if (guestIds.size() < BATCH_SIZE) {
        return;
      }
      lastGuestId = guestIds.getLast();
    }
  }
}
