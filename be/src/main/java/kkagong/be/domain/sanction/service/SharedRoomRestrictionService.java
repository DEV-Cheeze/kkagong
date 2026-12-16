package kkagong.be.domain.sanction.service;

import java.time.Clock;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.IntStream;
import kkagong.be.domain.sanction.repository.GuestSanctionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SharedRoomRestrictionService {

  private static final int LOCK_COUNT = 64;

  private final GuestSanctionRepository sanctions;
  private final Clock clock;
  private final List<Object> locks = IntStream.range(0, LOCK_COUNT).mapToObj(index -> new Object()).toList();

  public Object lockFor(long guestId) {
    // 입장·구독과 커밋 후 반납이 같은 게스트의 락을 공유하며, 락 개수는 고정한다.
    return locks.get(Math.floorMod(Long.hashCode(guestId), LOCK_COUNT));
  }

  public boolean isActive(long guestId) {
    // 저장 정밀도에 맞춰 만료 시각 직전에는 제한을 유지하고, 정확히 만료되면 해제한다.
    var now = clock.instant().truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC);
    return sanctions.hasActiveSharedRoomRestriction(guestId, now);
  }
}
