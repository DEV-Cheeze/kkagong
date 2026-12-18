package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import kkagong.be.domain.admin.repository.DailyFocusStatisticsRepository;
import kkagong.be.domain.admin.repository.DailyGuestRevisitRepository;
import kkagong.be.domain.admin.repository.DailyServiceActivityPeakRepository;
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

  private static final String SEOUL_TIME_ZONE = "Asia/Seoul";
  private static final ZoneId SEOUL_ZONE = ZoneId.of(SEOUL_TIME_ZONE);
  private static final Duration SAMPLE_RETENTION = Duration.ofDays(7);
  static final int DAILY_STATISTICS_RETENTION_DAYS = 90;

  private final RoomManager roomManager;
  private final GuestStompSessionRegistry guestSessions;
  private final ServiceActivitySampleRepository samples;
  private final DailyServiceActivityPeakRepository peaks;
  private final DailyGuestRevisitRepository revisits;
  private final DailyFocusStatisticsRepository focusStatistics;
  private final Clock clock;

  @Scheduled(cron = "0 * * * * *", zone = SEOUL_TIME_ZONE, scheduler = "adminStatisticsTaskScheduler")
  @Transactional
  public void collectSample() {
    Instant now = clock.instant();
    // 열린 방 수와 유효한 STOMP 게스트 수를 현재 메모리 상태에서 읽는다.
    int openRoomCount = roomManager.activeRoomCount();
    long connectedGuestCount = guestSessions.connectedGuestCount(now);

    // 같은 분의 여러 실행을 한 표본으로 묶는다.
    Instant sampledAt = now.truncatedTo(ChronoUnit.MINUTES);
    if (samples.insertIfAbsent(sampledAt, openRoomCount, connectedGuestCount) == 1) {
      // 저장된 표본의 서울 날짜와 시각을 같은 트랜잭션에서 일별 최고값에 반영한다.
      LocalDate statDate = LocalDate.ofInstant(sampledAt, SEOUL_ZONE);
      peaks.includeSample(statDate, sampledAt, openRoomCount, connectedGuestCount);
    }

    // 표본을 저장한 뒤 정확히 7일이 지난 행까지 정리한다.
    samples.deleteExpiredSamples(now.minus(SAMPLE_RETENTION));
  }

  @Scheduled(cron = "0 0 0 * * *", zone = SEOUL_TIME_ZONE, scheduler = "adminStatisticsTaskScheduler")
  @Transactional
  public void deleteExpiredDailyStatistics() {
    // 서울 자정에 최고값·재방문·집중 통계의 90일 지난 행을 정리한다.
    LocalDate cutoff = LocalDate.ofInstant(clock.instant(), SEOUL_ZONE)
        .minusDays(DAILY_STATISTICS_RETENTION_DAYS);
    peaks.deleteThrough(cutoff);
    revisits.deleteThrough(cutoff);
    focusStatistics.deleteThrough(cutoff);
  }
}
