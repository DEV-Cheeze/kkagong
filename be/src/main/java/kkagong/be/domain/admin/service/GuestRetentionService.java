package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.LocalDateTime;
import kkagong.be.domain.admin.dto.response.AdminGuestRetentionResponse;
import kkagong.be.domain.admin.entity.GuestRetentionAudit;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.GuestRetentionAuditRepository;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class GuestRetentionService {

  private final GuestRepository guests;
  private final GuestRetentionAuditRepository retentionAudits;
  private final Clock clock;

  @Transactional
  public AdminGuestRetentionResponse extendRetention(Long actorOperatorId, OperatorRole actorRole,
      Long guestId, LocalDateTime requestedExpiresAt, String reason) {
    // 보관 기한을 변경할 수 있는 운영자 역할을 확인한다.
    if (actorRole != OperatorRole.ADMIN) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }

    // 자동 삭제와 같은 행을 잠근 뒤 최신 게스트 상태를 읽는다.
    Guest guest = guests.lockGuestForUpdate(guestId)
        .flatMap(guests::findById)
        .orElseThrow(() -> new ErrorException(ErrorCode.ADMIN_TARGET_GUEST_NOT_FOUND));

    // 잠금 획득 후 확인한 만료 시각을 기준으로 연장을 검증하고 반영한다.
    LocalDateTime previousExpiresAt = guest.getExpiresAt();
    guest.extendRetentionTo(requestedExpiresAt);
    LocalDateTime newExpiresAt = guest.getExpiresAt();

    // 만료 시각 변경과 사유·전후 값을 담은 감사 기록을 함께 커밋한다.
    retentionAudits.save(new GuestRetentionAudit(actorOperatorId, actorRole, guestId,
        previousExpiresAt, newExpiresAt, reason.strip(), clock.instant()));
    return new AdminGuestRetentionResponse(guestId, newExpiresAt);
  }
}
