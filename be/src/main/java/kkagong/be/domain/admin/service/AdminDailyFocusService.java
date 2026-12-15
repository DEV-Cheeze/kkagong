package kkagong.be.domain.admin.service;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import kkagong.be.domain.admin.dto.response.AdminGuestDetailResponse.DailyFocusItem;
import kkagong.be.domain.admin.dto.response.AdminGuestDetailResponse.FocusSaveStatus;
import kkagong.be.domain.guest.repository.DailyFocusRepository;
import kkagong.be.domain.guest.repository.DailyFocusRepository.SavedFocusRow;
import kkagong.be.domain.guest.service.InMemoryVisitStore;
import kkagong.be.domain.guest.service.InMemoryVisitStore.PendingDailyFocus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
public class AdminDailyFocusService {

  private final DailyFocusRepository dailyFocusRepository;
  private final InMemoryVisitStore visitStore;

  public List<DailyFocusItem> getDailyFocus(long guestId) {
    var snapshot = readSnapshot(guestId, () -> dailyFocusRepository.findSavedTotalsByGuestId(guestId).stream()
        .collect(Collectors.toMap(SavedFocusRow::getFocusDate, SavedFocusRow::getTotalFocusMs)));

    // 아직 DB 행이 없는 날짜도 포함해 최신 날짜부터 표시한다.
    var dates = new TreeSet<LocalDate>(Comparator.reverseOrder());
    dates.addAll(snapshot.savedByDate().keySet());
    dates.addAll(snapshot.pendingByDate().keySet());
    return dates.stream()
        .map(date -> toDailyFocusItem(date, snapshot.savedByDate().getOrDefault(date, 0L),
            snapshot.pendingByDate().get(date)))
        .toList();
  }

  public Optional<DailyFocusItem> getDailyFocusForDate(long guestId, LocalDate focusDate) {
    var snapshot = readSnapshot(guestId, () -> dailyFocusRepository
        .findSavedTotalMsByGuestIdAndFocusDate(guestId, focusDate)
        .map(totalMs -> Map.of(focusDate, totalMs))
        .orElseGet(Map::of));

    // 저장 기록과 미저장 정산분이 모두 없으면 해당 날짜의 기록을 비워 둔다.
    Long savedMs = snapshot.savedByDate().get(focusDate);
    var pending = snapshot.pendingByDate().get(focusDate);
    if (savedMs == null && pending == null) {
      return Optional.empty();
    }
    return Optional.of(toDailyFocusItem(focusDate, savedMs == null ? 0L : savedMs, pending));
  }

  private DailyFocusSnapshot readSnapshot(long guestId, Supplier<Map<LocalDate, Long>> readSaved) {
    while (true) {
      // DB는 게스트 락 밖에서 읽고, 메모리 복사까지 저장 반영이 겹쳤을 때만 다시 조회한다.
      long persistenceVersion = visitStore.focusPersistenceVersion(guestId);
      var savedByDate = readSaved.get();
      var pendingByDate = visitStore.snapshotPendingFocus(guestId);
      if (persistenceVersion == visitStore.focusPersistenceVersion(guestId)) {
        return new DailyFocusSnapshot(savedByDate, pendingByDate);
      }
    }
  }

  private DailyFocusItem toDailyFocusItem(LocalDate date, long dbMs, PendingDailyFocus pending) {
    if (pending == null) {
      return new DailyFocusItem(date, dbMs, dbMs, 0L, FocusSaveStatus.SAVED);
    }

    // DB가 배치 결과를 이미 반영했다면 캐시의 이전 미저장분과 겹치는 시간을 한 번만 센다.
    long baselineMs = pending.persistedMs().orElse(dbMs);
    long savedMs = Math.max(dbMs, baselineMs);
    long totalMs = Math.max(savedMs, Math.addExact(baselineMs, pending.unpersistedMs()));
    long pendingMs = totalMs - savedMs;

    // 여전히 미저장분이 남은 날짜에서 정기 저장 대기와 재시도 대기를 구분한다.
    FocusSaveStatus pendingStatus = pending.retryPending()
        ? FocusSaveStatus.RETRY_PENDING : FocusSaveStatus.PENDING;
    FocusSaveStatus status = pendingMs == 0L ? FocusSaveStatus.SAVED : pendingStatus;
    return new DailyFocusItem(date, totalMs, savedMs, pendingMs, status);
  }

  private record DailyFocusSnapshot(Map<LocalDate, Long> savedByDate,
                                    Map<LocalDate, PendingDailyFocus> pendingByDate) {
  }
}
