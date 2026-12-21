package kkagong.be.domain.guest.service;

import jakarta.transaction.Transactional;
import java.time.LocalDateTime;
import kkagong.be.domain.admin.service.CaseEvidencePurgePlanner;
import kkagong.be.domain.guest.repository.GuestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class GuestDeletionService {

  private final GuestRepository guestRepository;
  private final CaseEvidencePurgePlanner evidencePurgePlanner;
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
    if (guestRepository.lockGuestForUpdate(guestId).isEmpty()) {
      return false;
    }

    // 삭제문이 문의·신고의 게스트 참조를 비우기 전에 연결된 사건 번호를 확보한다.
    var cases = evidencePurgePlanner.findCasesForGuest(guestId);
    int deleted;
    // 두 경로 모두 부모 행을 삭제하고, 네 소유 테이블은 같은 트랜잭션의 CASCADE로 정리한다.
    if (expiredOnly) {
      // 후보 조회 뒤 재방문이나 소셜 연동이 커밋될 수 있어 행 잠금 뒤 두 조건을 다시 확인한다.
      deleted = guestRepository.deleteExpiredGuestRow(guestId, LocalDateTime.now());
    } else {
      deleted = guestRepository.deleteGuestRow(guestId);
    }

    if (deleted == 0) {
      return false;
    }
    // 실제 삭제에 성공한 경우에만 완료된 사건의 자료별 파기 대상을 판정한다.
    evidencePurgePlanner.classifyAfterGuestDeletion(cases);
    // 삭제한 트랜잭션이 커밋됐을 때만 연결과 메모리 상태를 정리한다.
    events.publishEvent(new GuestDeleted(guestId));
    return true;
  }
}
