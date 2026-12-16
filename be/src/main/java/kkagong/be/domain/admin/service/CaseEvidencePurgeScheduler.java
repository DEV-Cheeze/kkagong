package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import kkagong.be.domain.admin.repository.CaseEvidencePurgeRepository;
import kkagong.be.domain.admin.service.CaseEvidencePurgeCandidates.Material;
import kkagong.be.domain.inquiry.service.S3InquiryAttachmentStorage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
public class CaseEvidencePurgeScheduler {

  private static final int BATCH_SIZE = 100;

  private final CaseEvidencePurgeRepository candidates;
  private final CaseEvidencePurgeWriter writer;
  private final S3InquiryAttachmentStorage storage;
  private final TaskScheduler scheduler;
  private final Clock clock;
  private final AtomicBoolean sweepQueued = new AtomicBoolean();

  public CaseEvidencePurgeScheduler(CaseEvidencePurgeRepository candidates, CaseEvidencePurgeWriter writer,
      S3InquiryAttachmentStorage storage, @Qualifier("caseEvidencePurgeTaskScheduler") TaskScheduler scheduler,
      Clock clock) {
    this.candidates = candidates;
    this.writer = writer;
    this.storage = storage;
    this.scheduler = scheduler;
    this.clock = clock;
  }

  @TransactionalEventListener
  public void requestPurge(CaseEvidencePurgeCandidates event) {
    // 삭제·완료가 커밋된 뒤 작업을 깨운다. 요청이 몰려도 대기 작업은 한 건으로 합친다.
    if (!sweepQueued.compareAndSet(false, true)) {
      return;
    }
    try {
      scheduler.schedule(() -> {
        sweepQueued.set(false);
        purgeDueEvidence();
      }, scheduler.getClock().instant());
    } catch (TaskRejectedException exception) {
      sweepQueued.set(false);
      // 예약할 수 없어도 DB 후보가 남아 다음 정기 실행에서 복구된다.
      log.warn("사건 자료 파기 작업 예약 실패", exception);
    }
  }

  @Scheduled(fixedDelayString = "${kkagong.admin.evidence-purge-interval-ms:60000}",
      initialDelayString = "${kkagong.admin.evidence-purge-interval-ms:60000}", scheduler = "caseEvidencePurgeTaskScheduler")
  public void purgeDueEvidence() {
    // 새로 만료된 승인과 이전에 실패한 자료를 DB에서 읽어 재시작 후에도 이어서 처리한다.
    Instant cutoff = clock.instant();
    long afterId = 0L;
    String afterType = "";
    while (true) {
      var batch = candidates.findCandidates(cutoff, afterId, afterType, BATCH_SIZE);
      for (Material material : batch) {
        try {
          purge(material);
        } catch (RuntimeException exception) {
          // 실패한 자료는 다음 실행에서 재시도하고 이번 배치의 나머지 자료는 계속 처리한다.
          log.warn("사건 자료 파기 실패. caseId={}, evidenceId={}, type={}", material.caseId(), material.evidenceId(),
              material.type(), exception);
        }
      }
      if (batch.size() < BATCH_SIZE) {
        return;
      }
      Material last = batch.getLast();
      afterId = last.evidenceId();
      afterType = last.type().name();
    }
  }

  private void purge(Material material) {
    switch (material.type()) {
      case INQUIRY_ORIGINAL -> writer.purgeInquiryOriginal(material);
      case REPORT_ORIGINAL -> writer.purgeReportOriginal(material);
      case INQUIRY_ATTACHMENT -> writer.startAttachmentPurge(material).ifPresent(objectKey -> {
        // 시작 상태를 커밋한 뒤 DB 락 밖에서 S3를 삭제한다. 실패하면 첨부 행과 S3 키가 남는다.
        storage.purge(objectKey);
        writer.finishAttachmentPurge(material);
      });
    }
  }
}
