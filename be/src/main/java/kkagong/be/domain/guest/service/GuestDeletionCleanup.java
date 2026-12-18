package kkagong.be.domain.guest.service;

import kkagong.be.domain.room.service.RoomService;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import kkagong.be.global.task.TimerTaskManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class GuestDeletionCleanup {

  private final GuestStompSessionRegistry sessions;
  private final RoomService roomService;
  private final GuestSessionRecoveryService recoveryService;
  private final InMemoryTimerStore timerStore;
  private final TimerTaskManager taskManager;
  private final InMemoryVisitStore visitStore;

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onGuestDeleted(GuestDeleted event) {
    long guestId = event.guestId();

    // 기존 탭의 STOMP 권한과 구독을 폐기한 뒤 소켓을 닫는다.
    sessions.revokeGuest(guestId);

    // 복구 유예를 지우고 좌석을 즉시 반납해 남은 방 구독자에게 퇴장을 알린다.
    recoveryService.clearGrace(guestId);
    roomService.leaveRoom(guestId);

    // 정산과 예약 작업이 사용하는 같은 게스트 락 안에서 타이머 및 집중시간 자료를 지운다.
    timerStore.clearGuest(guestId, () -> {
      taskManager.cancelEndTask(guestId);
      visitStore.clearGuestData(guestId);
    });
  }
}
