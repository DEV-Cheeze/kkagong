package kkagong.be.domain.admin.service;

import java.time.Clock;
import kkagong.be.domain.admin.dto.response.AdminGuestRoleResponse;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.entity.OperatorRoleAudit;
import kkagong.be.domain.admin.enums.GuestRole;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.event.OperatorRoleChanged;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.admin.repository.OperatorRoleAuditRepository;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OperatorRoleService {

  private final GuestRepository guests;
  private final OperatorAccountRepository operatorAccounts;
  private final OperatorRoleAuditRepository roleAudits;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @Transactional
  public AdminGuestRoleResponse changeRole(Long actorOperatorId, OperatorRole actorRole,
      Long guestId, GuestRole newRole, String reason) {
    if (actorRole != OperatorRole.ADMIN) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }

    // 게스트 행을 먼저 잠가 같은 대상을 변경하는 요청과 게스트 삭제의 순서를 맞춘다.
    guests.lockGuestForUpdate(guestId)
        .orElseThrow(() -> new ErrorException(ErrorCode.ADMIN_TARGET_GUEST_NOT_FOUND));
    OperatorAccount account = operatorAccounts.findByGuestId(guestId).orElse(null);
    if (account != null && account.getRole() == OperatorRole.ADMIN) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }

    // 현재 역할과 같으면 기존 결과를 돌려주고 감사 기록과 세션을 유지한다.
    GuestRole previousRole = account != null && account.isEnabled() ? GuestRole.MANAGER : GuestRole.USER;
    if (previousRole == newRole) {
      return new AdminGuestRoleResponse(guestId, newRole);
    }

    // 최초 승격은 운영 계정을 연결하고, 이후 변경은 해당 계정의 접근 권한을 갱신한다.
    if (account == null) {
      account = operatorAccounts.save(OperatorAccount.createManager(guestId));
    } else {
      account.changeManagerAccess(newRole == GuestRole.MANAGER);
    }

    // 변경 사유와 변경 전후 역할을 기록해 권한 변경과 함께 커밋한다.
    roleAudits.save(new OperatorRoleAudit(actorOperatorId, actorRole, guestId, previousRole,
        newRole, reason.strip(), clock.instant()));

    // 성공적으로 커밋된 변경만 대상 운영자의 이전 세션에 반영한다.
    events.publishEvent(new OperatorRoleChanged(account.getOperatorId(), account.getSessionVersion()));
    return new AdminGuestRoleResponse(guestId, newRole);
  }
}
