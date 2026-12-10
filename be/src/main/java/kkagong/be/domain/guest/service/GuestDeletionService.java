package kkagong.be.domain.guest.service;

import jakarta.transaction.Transactional;
import java.time.LocalDateTime;
import kkagong.be.domain.guest.repository.GuestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class GuestDeletionService {

  private final GuestRepository guestRepository;
  private final ApplicationEventPublisher events;

  @Transactional
  public boolean deleteGuest(Long guestId) {
    return deleteGuestWithLock(guestId, false);
  }

  @Transactional
  public boolean deleteExpiredGuest(Long guestId) {
    return deleteGuestWithLock(guestId, true);
  }

  private boolean deleteGuestWithLock(Long guestId, boolean expiredOnly) {
    // 집중시간 저장의 FOR KEY SHARE와 같은 게스트 행에 FOR UPDATE를 잡는다.
    if (guestRepository.lockGuestForDeletion(guestId).isEmpty()) {
      return false;
    }

    int deleted;
    // 두 경로 모두 부모 행을 삭제하고, 네 소유 테이블은 같은 트랜잭션의 CASCADE로 정리한다.
    if (expiredOnly) {
      // 잠금 대기 중 재방문이 만료 시각을 갱신했을 수 있어 삭제문에서 현재 값을 다시 검사한다.
      deleted = guestRepository.deleteExpiredGuestRow(guestId, LocalDateTime.now());
    } else {
      deleted = guestRepository.deleteGuestRow(guestId);
    }

    if (deleted == 0) {
      return false;
    }
    // 삭제한 트랜잭션이 커밋됐을 때만 연결과 메모리 상태를 정리한다.
    events.publishEvent(new GuestDeleted(guestId));
    return true;
  }
}
