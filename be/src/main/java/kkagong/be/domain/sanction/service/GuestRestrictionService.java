package kkagong.be.domain.sanction.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import kkagong.be.domain.sanction.entity.GuestSanction;
import kkagong.be.domain.sanction.repository.GuestSanctionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class GuestRestrictionService {

  private static final int LOCK_COUNT = 64;

  private final GuestSanctionRepository sanctions;
  private final Clock clock;
  private final List<Object> locks = IntStream.range(0, LOCK_COUNT).mapToObj(index -> new Object()).toList();

  public Object lockFor(long guestId) {
    // 입장·구독과 커밋 후 반납이 같은 게스트의 락을 공유하며, 락 개수는 고정한다.
    return locks.get(Math.floorMod(Long.hashCode(guestId), LOCK_COUNT));
  }

  public boolean isSharedRoomRestricted(long guestId) {
    return sanctions.hasActiveSharedRoomRestriction(guestId, checkedAt());
  }

  public boolean isFullServiceRestricted(long guestId) {
    return findFullServiceRestriction(guestId).isPresent();
  }

  public Optional<GuestSanction> findFullServiceRestriction(long guestId) {
    return sanctions.findActiveFullServiceRestriction(guestId, checkedAt());
  }

  private OffsetDateTime checkedAt() {
    // PostgreSQL 저장 정밀도로 내림해 만료 시각 직전까지 제한을 유지한다.
    return clock.instant().truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC);
  }
}
