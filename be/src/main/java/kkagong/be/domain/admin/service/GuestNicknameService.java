package kkagong.be.domain.admin.service;

import java.time.Clock;
import kkagong.be.domain.admin.dto.response.AdminGuestNicknameResponse;
import kkagong.be.domain.admin.entity.GuestNicknameAudit;
import kkagong.be.domain.admin.entity.GuestNicknameAudit.Action;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.GuestNicknameAuditRepository;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.room.event.GuestProfileChanged;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class GuestNicknameService {

  private final GuestRepository guests;
  private final GuestNicknameAuditRepository nicknameAudits;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @Transactional
  public AdminGuestNicknameResponse changeNickname(Long actorOperatorId, OperatorRole actorRole,
      Long guestId, String nickname, String reason) {
    return updateNickname(actorOperatorId, actorRole, guestId, nickname, reason, Action.CHANGE);
  }

  @Transactional
  public AdminGuestNicknameResponse resetNickname(Long actorOperatorId, OperatorRole actorRole,
      Long guestId, String reason) {
    // 가입 기본 이름을 적용하고 변경이 있으면 초기화 조치로 기록한다.
    return updateNickname(actorOperatorId, actorRole, guestId, Guest.DEFAULT_NICKNAME, reason,
        Action.RESET);
  }

  private AdminGuestNicknameResponse updateNickname(Long actorOperatorId, OperatorRole actorRole,
      Long guestId, String nickname, String reason, Action action) {
    // 대상 행을 잠그기 전에 관리자 역할과 필수 사유를 확인한다.
    if (actorRole != OperatorRole.ADMIN) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
    if (reason == null || reason.isBlank()) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 삭제와 다른 운영 변경에 사용하는 행을 잠근 뒤 이전 이름을 읽는다.
    Guest guest = guests.lockGuestForUpdate(guestId)
        .flatMap(guests::findById)
        .orElseThrow(() -> new ErrorException(ErrorCode.ADMIN_TARGET_GUEST_NOT_FOUND));
    String previousNickname = guest.getNickname();

    // 게스트가 공통 규칙으로 정규화하고 검증한 이름을 적용한다.
    guest.changeNickname(nickname);
    String newNickname = guest.getNickname();

    if (!previousNickname.equals(newNickname)) {
      // 실제 변경의 사유와 전후 이름을 닉네임과 함께 커밋한다.
      nicknameAudits.save(new GuestNicknameAudit(actorOperatorId, actorRole, guestId, action,
          previousNickname, newNickname, reason.strip(), clock.instant()));

      // 공개 프로필을 읽는 기존 방 리스너는 커밋 후에 실행된다.
      events.publishEvent(new GuestProfileChanged(guestId));
    }
    return new AdminGuestNicknameResponse(guestId, newNickname);
  }
}
