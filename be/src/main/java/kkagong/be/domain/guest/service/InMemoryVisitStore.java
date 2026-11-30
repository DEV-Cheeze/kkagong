package kkagong.be.domain.guest.service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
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
    return getOrLoadDailyFocus(dailyFocusId).totalMs();
  }

  void addSettledFocus(Long guestId, Map<LocalDate, Long> focusMsByDate) {
    Map<DailyFocusId, DailyFocusTotal> updatedTotals = new HashMap<>();
    long visitTotalMs = findVisitByGuestId(guestId);

    // 자정을 넘겨 여러 날짜를 정산할 때도 기준값을 모두 읽은 뒤 증가분을 반영한다.
    for (var entry : focusMsByDate.entrySet()) {
      DailyFocusId id = new DailyFocusId(guestId, entry.getKey());
      DailyFocusTotal total = getOrLoadDailyFocus(id);
      long addedMs = entry.getValue();
      updatedTotals.put(id, new DailyFocusTotal(Math.addExact(total.totalMs(), addedMs),
          total.persistedMs()));
      visitTotalMs = Math.addExact(visitTotalMs, addedMs);
    }

    dailyFocusMsByKey.putAll(updatedTotals);
    visitsByGuestId.put(guestId, visitTotalMs);
    pendingWrites.addAll(updatedTotals.keySet());
  }

  private DailyFocusTotal getOrLoadDailyFocus(DailyFocusId dailyFocusId) {
    return dailyFocusMsByKey.computeIfAbsent(dailyFocusId, id -> {
      long dbTotalMs = dailyFocusRepository.findById(id).map(DailyFocus::getTotalFocusMs).orElse(0L);
      return new DailyFocusTotal(dbTotalMs, dbTotalMs);
    });
  }

  public record DailyFocusTotal(long totalMs, long persistedMs) {
  }
}
