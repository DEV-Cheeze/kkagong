package kkagong.be.domain.guest.service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import kkagong.be.domain.guest.dto.DailyFocusSaveSnapshot;
import kkagong.be.domain.guest.dto.FocusQueryJson;
import kkagong.be.domain.guest.entity.DailyFocus;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.repository.DailyFocusRepository;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class InMemoryVisitStore {

  private final DailyFocusRepository dailyFocusRepository;
  private final InMemoryTimerStore timerStore;
  private final ConcurrentMap<Long, Long> visitsByGuestId = new ConcurrentHashMap<>();
  private final ConcurrentMap<DailyFocusId, DailyFocusTotal> dailyFocusMsByKey =
      new ConcurrentHashMap<>();
  private final Set<DailyFocusId> pendingWrites = ConcurrentHashMap.newKeySet();

  public Long findVisitByGuestId(Long guestId) {
    return visitsByGuestId.getOrDefault(guestId, 0L);
  }

  public Set<DailyFocusId> pendingWritesGuestIds() {
    return Set.copyOf(pendingWrites);
  }

  public Long findDailyFocusByKey(DailyFocusId dailyFocusId) {
    return dailyFocusMsByKey.compute(dailyFocusId, (id, current) -> {
      if (current != null && current.persistedMs().isPresent()) {
        return current;
      }
      long dbTotalMs = dailyFocusRepository.findById(id).map(DailyFocus::getTotalFocusMs).orElse(0L);
      long unpersistedMs = current == null ? 0L : current.unpersistedMs();
      return new DailyFocusTotal(unpersistedMs, OptionalLong.of(dbTotalMs));
    }).totalMs();
  }

  void addSettledFocus(Long guestId, Map<LocalDate, Long> focusMsByDate) {
    Map<DailyFocusId, DailyFocusTotal> updatedTotals = new HashMap<>();
    long visitTotalMs = findVisitByGuestId(guestId);

    // 타이머 전환에서는 증가분만 기록한다. DB 기준값은 누적을 조회할 때 합친다.
    for (var entry : focusMsByDate.entrySet()) {
      DailyFocusId id = new DailyFocusId(guestId, entry.getKey());
      DailyFocusTotal total = dailyFocusMsByKey.getOrDefault(id, DailyFocusTotal.EMPTY);
      long addedMs = entry.getValue();
      updatedTotals.put(id, new DailyFocusTotal(Math.addExact(total.unpersistedMs(), addedMs),
          total.persistedMs()));
      visitTotalMs = Math.addExact(visitTotalMs, addedMs);
    }

    dailyFocusMsByKey.putAll(updatedTotals);
    visitsByGuestId.put(guestId, visitTotalMs);
    pendingWrites.addAll(updatedTotals.keySet());
  }

  public Optional<DailyFocusSaveSnapshot> selectPersistItems(DailyFocusId dailyFocusId){
    var dailyFocus = dailyFocusMsByKey.get(dailyFocusId);
    if(dailyFocus == null || dailyFocus.unpersistedMs == 0){
      pendingWrites.remove(dailyFocusId);
      return Optional.empty();
    }

    long oldUnpersistedMs = dailyFocus.unpersistedMs();
    long totalMsToSave = findDailyFocusByKey(dailyFocusId);

    FocusQueryJson queryRow = new FocusQueryJson(dailyFocusId.getGuestId(), dailyFocusId.getFocusDate(), totalMsToSave);

    return Optional.of(new DailyFocusSaveSnapshot(dailyFocusId ,queryRow, oldUnpersistedMs));
  }

  public void applyChangesToMemory(List<DailyFocusSaveSnapshot> dailyFocusSaveSnapshots) {
    for(var snapshot : dailyFocusSaveSnapshots){
      var id = snapshot.id();
      timerStore.readLocked(id.getGuestId(), ignored -> {
        var latestDailyFocus = dailyFocusMsByKey.get(snapshot.id());
        if(latestDailyFocus == null){
          return null;
        }

        long remainingMs = Math.max(0L, latestDailyFocus.unpersistedMs() - snapshot.oldUnpersistedMs());

        dailyFocusMsByKey.put(snapshot.id(),
            new DailyFocusTotal(remainingMs, OptionalLong.of(snapshot.queryRow().totalMs())));

        if(remainingMs == 0L) {
          pendingWrites.remove(snapshot.id());
        }
        return null;
      });
    }
  }

  private record DailyFocusTotal(long unpersistedMs, OptionalLong persistedMs) {
    private static final DailyFocusTotal EMPTY = new DailyFocusTotal(0L, OptionalLong.empty());

    long totalMs() {
      return Math.addExact(persistedMs.orElseThrow(), unpersistedMs);
    }
  }
}
