package kkagong.be.domain.guest.service;

import jakarta.transaction.Transactional;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import kkagong.be.domain.guest.dto.DailyFocusSaveSnapshot;
import kkagong.be.domain.guest.dto.FocusQueryJson;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.repository.DailyFocusRepository;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Component
@RequiredArgsConstructor
public class FocusSettlementScheduler {

  private static final long INTERVAL_MS = 60_000L;
  private static final long PERSIST_INTERVAL_MS = 3_600_000L;
  private static final int PERSIST_CHUNK_SIZE = 100;

  private final InMemoryTimerStore timerStore;
  private final InMemoryVisitStore visitStore;
  private final FocusSettlementService focusSettlementService;
  private final Clock clock;
  private final ChunkWriter chunkWriter;

  @Scheduled(fixedRate = INTERVAL_MS, initialDelay = INTERVAL_MS,
      scheduler = "focusSettlementTaskScheduler")
  public void settleRunningFocus() {
    Instant now = clock.instant();
    for (Long guestId : timerStore.runningFocusGuestIds()) {
      try {
        // 스냅샷을 만든 뒤 상태가 바뀌었는지는 settle()이 게스트 락 안에서 다시 확인한다.
        focusSettlementService.settle(guestId, now);
      } catch (RuntimeException exception) {
        log.warn("집중시간 정산 실패 guestId={}", guestId, exception);
      }
    }
  }

  @Scheduled(fixedRate = PERSIST_INTERVAL_MS, initialDelay = PERSIST_INTERVAL_MS,
      scheduler = "focusPersistenceTaskScheduler")
  public void persistPendingFocus() {
    //락 걸기
    List<DailyFocusSaveSnapshot> snapshots = new ArrayList<>();
    for(DailyFocusId id : visitStore.pendingWritesGuestIds()) {
      //변경 대상 일괄 검색
      try {
        timerStore.readLocked(id.getGuestId(), ignored ->
          visitStore.selectPersistItems(id)
        ).ifPresent(snapshots::add);
      } catch (DataAccessException ex) {
        log.warn("집중시간 DB 기준값 조회 실패 id={}", id, ex);
      }
    }
    //락 해제
    //DB 저장 (청크)
    for(int start = 0; start < snapshots.size(); start += PERSIST_CHUNK_SIZE) {
      int end = Math.min(start + PERSIST_CHUNK_SIZE, snapshots.size());
      var chunk = snapshots.subList(start, end);

      List<DailyFocusSaveSnapshot> saved;
      try {
        saved = chunkWriter.saveChunk(chunk).orElseGet(List::of);
      } catch (DataAccessException | TransactionException ex) {
        log.warn("집중시간 청크 저장 실패 start={}, end={}", start, end, ex);
        continue;
      }

      //변경사항 메모리에 다시 적재 (락 필요)
      visitStore.applyChangesToMemory(saved);
      //락 해제
    }
  }

}
