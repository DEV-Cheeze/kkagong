package kkagong.be.domain.sanction.service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.notification.enums.GuestNotificationType;
import kkagong.be.domain.notification.event.GuestNotificationRequested;
import kkagong.be.domain.sanction.entity.GuestSanction;
import kkagong.be.domain.sanction.enums.GuestAccessScope;
import kkagong.be.domain.sanction.repository.GuestSanctionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class GuestSanctionReleaseNotifier {

  private static final PageRequest STRONGEST_ONLY = PageRequest.of(0, 1);

  private final GuestRepository guests;
  private final GuestSanctionRepository sanctions;
  private final ApplicationEventPublisher events;

  @Transactional(propagation = Propagation.MANDATORY)
  public void recordManualRelease(long guestId, GuestSanction sanction) {
    // 관리자 해제 트랜잭션이 게스트 행을 잠근 상태에서 다른 제한의 효력을 확인한다.
    recordReleaseIfAccessImproves(guestId, sanction, sanction.getReleasedAt(), false);
  }

  @Transactional
  public void processExpiration(long guestId, Instant expiresAt) {
    // 제재 적용·수동 해제·게스트 삭제와 같은 행을 잠가 만료 묶음을 한 번만 판정한다.
    if (guests.lockGuestForUpdate(guestId).isEmpty()) {
      return;
    }
    var expired = sanctions.findUncheckedExpirations(guestId, expiresAt);
    if (expired.isEmpty()) {
      return;
    }

    // 같은 시각의 만료를 한 번에 처리하고 가장 강한 제한 하나를 알림의 원본으로 삼는다.
    expired.forEach(GuestSanction::markExpirationChecked);
    recordReleaseIfAccessImproves(guestId, expired.getFirst(), expiresAt, true);
  }

  private void recordReleaseIfAccessImproves(long guestId, GuestSanction ended, Instant at, boolean expiration) {
    // 늦게 실행된 만료 배치도 실제 만료 시각에 유효했던 제한을 기준으로 판단한다.
    // 같은 시각의 수동 해제는 만료 다음에 비교해 해제 알림을 중복 발행하지 않는다.
    Instant releaseCutoff = expiration ? at.minus(1, ChronoUnit.MICROS) : at;
    var remaining = sanctions.findRemainingRestrictionTypes(guestId, ended.getSanctionId(),
        at, releaseCutoff, STRONGEST_ONLY).stream().findFirst()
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
