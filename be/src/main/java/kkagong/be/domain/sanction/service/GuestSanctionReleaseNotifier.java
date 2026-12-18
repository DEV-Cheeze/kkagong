package kkagong.be.domain.sanction.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.notification.enums.GuestNotificationType;
import kkagong.be.domain.notification.event.GuestNotificationRequested;
import kkagong.be.domain.sanction.entity.GuestSanction;
import kkagong.be.domain.sanction.enums.GuestAccessScope;
import kkagong.be.domain.sanction.event.GuestSanctionManuallyReleased;
import kkagong.be.domain.sanction.repository.GuestSanctionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
@RequiredArgsConstructor
public class GuestSanctionReleaseNotifier {

  private static final PageRequest STRONGEST_ONLY = PageRequest.of(0, 1);

  private final GuestRepository guests;
  private final GuestSanctionRepository sanctions;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
  public void onManualReleaseCommitted(GuestSanctionManuallyReleased event) {
    processPendingManualReleases(event.guestId());
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void processPendingManualReleases(long guestId) {
    if (guests.lockGuestForUpdate(guestId).isPresent()) {
      observePendingManualReleasesUnderGuestLock(guestId);
    }
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void observePendingManualReleasesUnderGuestLock(long guestId) {
    var pending = sanctions.findPendingManualReleases(guestId);
    if (pending.isEmpty()) {
      return;
    }

    // 커밋된 해제를 처음 확인한 쪽이 시각을 기록한다. 이후 만료 판정도 같은 시각을 사용한다.
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    Instant observedAt = pending.stream().map(GuestSanction::getReleasedAt).max(Comparator.naturalOrder())
        .filter(now::isBefore).orElse(now);
    pending.forEach(sanction -> sanction.observeManualRelease(observedAt));

    // 같은 시각의 수동 해제와 자동 만료를 함께 처리해 중간 이용 범위가 알림으로 남지 않게 한다.
    var expired = markExpirationsChecked(guestId, observedAt);
    var manuallyEnded = pending.stream()
        .filter(sanction -> sanction.getExpiresAt() == null || observedAt.isBefore(sanction.getExpiresAt()));
    Stream.concat(expired.stream(), manuallyEnded)
        .reduce((first, second) -> GuestAccessScope.forSanction(first.getType())
            .allowsMoreThan(GuestAccessScope.forSanction(second.getType())) ? second : first)
        .ifPresent(ended -> recordReleaseIfAccessImproves(guestId, ended, observedAt));
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void processExpiration(long guestId, Instant expiresAt) {
    // 제재 적용·수동 해제·게스트 삭제와 같은 행을 잠가 만료 묶음을 한 번만 판정한다.
    if (guests.lockGuestForUpdate(guestId).isEmpty()) {
      return;
    }
    // 해제가 커밋되기 전에 대기한 배치도 커밋 확인 시각을 확정한 뒤 과거 만료 시점의 범위를 비교한다.
    observePendingManualReleasesUnderGuestLock(guestId);
    // 같은 시각의 만료를 한 번에 처리하고 가장 강한 제한 하나를 알림의 원본으로 삼는다.
    markExpirationsChecked(guestId, expiresAt).stream().findFirst()
        .ifPresent(ended -> recordReleaseIfAccessImproves(guestId, ended, expiresAt));
  }

  private List<GuestSanction> markExpirationsChecked(long guestId, Instant at) {
    var expired = sanctions.findUncheckedExpirations(guestId, at);
    expired.forEach(GuestSanction::markExpirationChecked);
    return expired;
  }

  private void recordReleaseIfAccessImproves(long guestId, GuestSanction ended, Instant at) {
    // 늦게 실행된 만료 배치도 해당 시각에 끝난 제한을 모두 제외한 뒤 이용 범위를 계산한다.
    var remaining = sanctions.findRemainingRestrictionTypes(guestId, at, STRONGEST_ONLY).stream().findFirst()
        .map(GuestAccessScope::forSanction).orElse(GuestAccessScope.FULL_ACCESS);
    if (!remaining.allowsMoreThan(GuestAccessScope.forSanction(ended.getType()))) {
      return;
    }

    // 이후 제한이 달라져도 알림에는 이 조치로 실제 복구된 범위를 사용할 수 있게 저장한다.
    ended.recordAccessScopeAfterRelease(remaining);
    events.publishEvent(new GuestNotificationRequested(guestId, GuestNotificationType.SANCTION_RELEASED,
        ended.getSanctionId(), at));
  }
}
