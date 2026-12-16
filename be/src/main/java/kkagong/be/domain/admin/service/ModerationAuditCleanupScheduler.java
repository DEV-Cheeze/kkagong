package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import kkagong.be.domain.admin.repository.ModerationAuditCleanupRepository;
import kkagong.be.domain.admin.repository.ModerationAuditCleanupRepository.AuditTable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@Profile("postgresql")
@RequiredArgsConstructor
public class ModerationAuditCleanupScheduler {

  private static final int BATCH_SIZE = 500;

  private final ModerationAuditCleanupRepository audits;
  private final Clock clock;

  @Scheduled(cron = "${kkagong.admin.moderation-audit-cleanup-cron:0 15 * * * *}", zone = "Asia/Seoul",
      scheduler = "caseEvidencePurgeTaskScheduler")
  public void deleteExpiredAudits() {
    // 세 테이블을 같은 시각으로 판정하고 PostgreSQL 정밀도보다 이르게 파기되지 않도록 내림한다.
    Instant cutoff = clock.instant().truncatedTo(ChronoUnit.MICROS);
    for (AuditTable table : AuditTable.values()) {
      try {
        int deleted;
        do {
          // 각 청크를 별도로 커밋해 배치 전체가 끝날 때까지 잠금을 보유하지 않는다.
          deleted = audits.deleteExpiredBatch(table, cutoff, BATCH_SIZE);
        } while (deleted == BATCH_SIZE);
      } catch (RuntimeException exception) {
        // 실패한 감사 행은 다음 실행에서 다시 조회하고 다른 테이블 정리는 이어 간다.
        log.warn("운영 감사 이력 만료 정리 실패. auditTable={}", table, exception);
      }
    }
  }
}
