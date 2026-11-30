package kkagong.be.domain.guest.service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import kkagong.be.domain.guest.entity.DailyFocus;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.repository.DailyFocusRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class InMemoryVisitStore {

  private final DailyFocusRepository dailyFocusRepository;

  private final ConcurrentMap<Long, Long> visitsByGuestId = new ConcurrentHashMap<>();
  private final ConcurrentMap<DailyFocusId, DailyFocusTotal> dailyFocusMsByKey =
      new ConcurrentHashMap<>();
  private final Set<DailyFocusId> pendingWrites = ConcurrentHashMap.newKeySet();

  public Long findVisitByGuestId(Long guestId) {
    return visitsByGuestId.getOrDefault(guestId, 0L);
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

  private record DailyFocusTotal(long unpersistedMs, OptionalLong persistedMs) {
    private static final DailyFocusTotal EMPTY = new DailyFocusTotal(0L, OptionalLong.empty());

    long totalMs() {
      return Math.addExact(persistedMs.orElseThrow(), unpersistedMs);
    }
  }
}
