package kkagong.be.domain.guest.service;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import kkagong.be.domain.guest.entity.DailyFocus;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.repository.DailyFocusRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class InMemoryVisitStore {

  private final DailyFocusRepository dailyFocusRepository;

  private final static ConcurrentHashMap<Long, Long> visitsByGuestId = new ConcurrentHashMap<>();
  private final static ConcurrentHashMap<DailyFocusId, DailyFocusTotal> dailyFocusMsByKey = new ConcurrentHashMap<>();

  public Long findVisitByGuestId(Long guestId) {
    return visitsByGuestId.getOrDefault(guestId, 0L);
  }

  public Long findDailyFocusByKey(DailyFocusId dailyFocusId) {
    return dailyFocusMsByKey.computeIfAbsent(dailyFocusId, id -> {
      long dbTotalMs = dailyFocusRepository.findById(id).map(DailyFocus::getTotalFocusMs).orElse(0L);
      return new DailyFocusTotal(dbTotalMs, dbTotalMs);
    }).totalMs();
  }

  public record DailyFocusTotal(long totalMs, long persistedMs){

  }
}
