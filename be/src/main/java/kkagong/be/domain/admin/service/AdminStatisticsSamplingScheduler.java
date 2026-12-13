package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import kkagong.be.domain.admin.repository.DailyGuestRevisitRepository;
import kkagong.be.domain.admin.repository.ServiceActivitySampleRepository;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class AdminStatisticsSamplingScheduler {

  private static final Duration SAMPLE_RETENTION = Duration.ofDays(7);

  private final RoomManager roomManager;
  private final GuestStompSessionRegistry guestSessions;
  private final ServiceActivitySampleRepository samples;
  private final DailyGuestRevisitRepository revisits;
  private final Clock clock;

  @Scheduled(cron = "0 * * * * *", zone = "Asia/Seoul", scheduler = "adminStatisticsTaskScheduler")
  @Transactional
  public void collectSample() {
    Instant now = clock.instant();
    // 열린 방 수와 유효한 STOMP 게스트 수를 현재 메모리 상태에서 읽는다.
    int openRoomCount = roomManager.activeRoomCount();
    long connectedGuestCount = guestSessions.connectedGuestCount(now);

    // 같은 분의 여러 실행을 한 표본으로 묶는다.
    Instant sampledAt = now.truncatedTo(ChronoUnit.MINUTES);
    samples.insertIfAbsent(sampledAt, openRoomCount, connectedGuestCount);

    // 표본을 저장한 뒤 정확히 7일이 지난 행까지 정리한다.
    samples.deleteExpiredSamples(now.minus(SAMPLE_RETENTION));
  }

  @Scheduled(cron = "0 0 0 * * *", zone = "Asia/Seoul", scheduler = "adminStatisticsTaskScheduler")
  @Transactional
  public void deleteExpiredRevisits() {
    // 서울 날짜가 바뀌면 보관 기간이 지난 재방문 합계를 정리한다.
    LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneId.of("Asia/Seoul"));
    revisits.deleteThrough(today.minusDays(90));
  }
}
