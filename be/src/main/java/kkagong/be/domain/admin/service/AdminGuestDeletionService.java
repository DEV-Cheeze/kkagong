package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import kkagong.be.domain.admin.entity.GuestDeletionAudit;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.GuestDeletionAuditRepository;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.guest.service.GuestDeletionService;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminGuestDeletionService {

  private final GuestDeletionService guestDeletion;
  private final GuestDeletionAuditRepository deletionAudits;
  private final OperatorAccountRepository operatorAccounts;
  private final Clock clock;

  @Transactional
  public void deleteGuest(long guestId, long operatorId, OperatorRole role, long sessionVersion, String reason) {
    // 서비스에서도 관리자 권한과 감사에 남길 사유를 확인한다.
    if (role != OperatorRole.ADMIN) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
    if (reason == null || reason.isBlank()) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 현재 세션의 관리자 계정을 확인하고 삭제 트랜잭션이 끝날 때까지 권한 변경과 순서를 맞춘다.
    var administrator = operatorAccounts.findEnabledByIdForShare(operatorId)
        .filter(account -> account.getRole() == OperatorRole.ADMIN && account.getSessionVersion() == sessionVersion)
        .orElseThrow(() -> new ErrorException(ErrorCode.UNAUTHORIZED));

    // 대상 행 잠금, 소유 자료 삭제, 커밋 후 실시간 상태 정리는 공통 삭제 흐름을 사용한다.
    if (!guestDeletion.deleteGuest(guestId)) {
      throw new ErrorException(ErrorCode.ADMIN_TARGET_GUEST_NOT_FOUND);
    }

    // 같은 트랜잭션에 감사 이력을 저장한다. 저장이 실패하면 삭제도 롤백된다.
    deletionAudits.save(new GuestDeletionAudit(administrator.getOperatorId(), administrator.getRole(), guestId,
        reason.strip(), clock.instant().truncatedTo(ChronoUnit.MICROS)));
  }
}
