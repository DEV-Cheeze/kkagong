package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import kkagong.be.domain.admin.dto.response.AdminGuestIpRevealResponse;
import kkagong.be.domain.admin.entity.GuestIpRevealAudit;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.GuestIpRevealAuditRepository;
import kkagong.be.domain.guest.repository.GuestLastAccessIpRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class GuestAccessIpRevealService {

  private final Optional<GuestLastAccessIpRepository> lastAccessIps;
  private final GuestIpRevealAuditRepository revealAudits;
  private final Clock clock;

  @Transactional
  public AdminGuestIpRevealResponse reveal(Long actorOperatorId, OperatorRole actorRole,
      Long guestId, String reason) {
    // 민감 정보에 접근하기 전에 관리자 역할과 필수 열람 사유를 확인한다.
    if (actorRole != OperatorRole.ADMIN) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
    if (reason == null || reason.isBlank()) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 같은 열람 시각을 기준으로 30일 미만인 최신 IP를 조회한다.
    Instant viewedAt = clock.instant();
    var accessIp = lastAccessIps
        .flatMap(repository -> repository.findCurrentIpForReveal(guestId, viewedAt))
        .orElseThrow(() -> new ErrorException(ErrorCode.ADMIN_GUEST_ACCESS_IP_NOT_FOUND));

    // 운영자와 대상, 사유, 시각만 감사 이력에 저장하고 트랜잭션 커밋을 거쳐 반환한다.
    revealAudits.save(new GuestIpRevealAudit(actorOperatorId, actorRole, guestId,
        reason.strip(), viewedAt));
    return new AdminGuestIpRevealResponse(guestId, accessIp.ipAddress(), accessIp.collectedAt());
  }
}
