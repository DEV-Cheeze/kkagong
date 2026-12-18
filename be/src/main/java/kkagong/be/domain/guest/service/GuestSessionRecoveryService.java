package kkagong.be.domain.guest.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import kkagong.be.domain.room.service.RoomService;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.room.RoomParticipant;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import kkagong.be.global.stomp.event.FirstGuestSessionConnected;
import kkagong.be.global.stomp.event.LastGuestSessionDisconnected;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class GuestSessionRecoveryService {

  private static final Duration RECOVERY_GRACE = Duration.ofSeconds(60);

  private final GuestStompSessionRegistry sessions;
  private final InMemoryVisitStore visits;
  private final RoomManager rooms;
  private final RoomService roomService;
  private final Clock clock;
  private final ConcurrentMap<Long, RecoveryGrace> graceByGuestId = new ConcurrentHashMap<>();

  @EventListener
  @Order(Ordered.HIGHEST_PRECEDENCE)
  public void beginGrace(LastGuestSessionDisconnected event) {
    // 마지막 탭이 끊긴 시각을 기준으로 유예를 기록한다. 좌석과 방문은 그 자리에 보관한다.
    // 만료 검사도 게스트 세션 락을 쓰므로 같은 단절 이벤트의 타이머 정산이 끝난 뒤 정리한다.
    graceByGuestId.computeIfAbsent(event.guestId(), guestId -> new RecoveryGrace(
        event.disconnectedAt().plus(RECOVERY_GRACE),
        rooms.findParticipation(guestId).map(RoomParticipant::participationId).orElse(null)));
  }

  @EventListener
  public void recoverOnFirstConnection(FirstGuestSessionConnected event) {
    long guestId = event.guestId();
    Instant connectedAt = clock.instant();
    RecoveryGrace grace = graceByGuestId.get(guestId);

    if (grace != null) {
      // 정확히 마감 시각에 도착해도 기존 방문과 좌석을 먼저 정리한다.
      if (grace.isDue(connectedAt)) {
        endGrace(guestId, grace);
      }
      // 마감 전 접속이면 기존 배정과 방문을 사용하고 유예 기록만 없앤다.
      graceByGuestId.remove(guestId);
    }
    // 유예가 만료됐거나 첫 방문이면 인증된 새 연결부터 방문을 기록한다.
    visits.startVisitIfAbsent(guestId, connectedAt);
  }

  @Scheduled(fixedDelay = 1_000, scheduler = "stompHeartbeatTaskScheduler")
  public void expireDueGraces() {
    Instant now = clock.instant();
    graceByGuestId.forEach((guestId, grace) -> {
      if (grace.isDue(now)) {
        expireGraceIfDue(guestId);
      }
    });
  }

  public void expireGraceIfDue(long guestId) {
    RecoveryGrace observed = graceByGuestId.get(guestId);
    if (observed == null || !observed.isDue(clock.instant())) {
      return;
    }

    sessions.whileDisconnected(guestId, () -> {
      // 락을 기다리는 동안 복구했거나 다른 단절로 다시 유예에 들어갔다면 이전 검사는 건너뛴다.
      if (graceByGuestId.get(guestId) == observed && observed.isDue(clock.instant())) {
        endGrace(guestId, observed);
        graceByGuestId.remove(guestId);
      }
    });
  }

  void clearGrace(long guestId) {
    // 자료 삭제에서는 기존 유예 시각에 관계없이 복구 정보를 제거한다.
    graceByGuestId.remove(guestId);
  }

  private void endGrace(long guestId, RecoveryGrace grace) {
    // 단절 전 방문의 누적만 지운다. 오늘 누적과 타이머의 일시정지 잔여시간은 별도 생명주기를 따른다.
    visits.endVisit(guestId);
    if (grace.participationId() != null) {
      roomService.releaseExpiredSeat(guestId, grace.participationId());
    }
  }

  private record RecoveryGrace(Instant expiresAt, UUID participationId) {

    boolean isDue(Instant now) {
      return !now.isBefore(expiresAt);
    }
  }
}
