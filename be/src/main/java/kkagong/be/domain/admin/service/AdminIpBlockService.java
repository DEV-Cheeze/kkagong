package kkagong.be.domain.admin.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import kkagong.be.domain.admin.dto.request.AdminIpBlockRequest;
import kkagong.be.domain.admin.dto.response.AdminIpBlockHistoryResponse;
import kkagong.be.domain.admin.dto.response.AdminIpBlockResponse;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.event.IpAddressBlocked;
import kkagong.be.domain.admin.repository.IpBlockRepository;
import kkagong.be.domain.admin.repository.IpBlockRepository.AuditAction;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.security.ClientIpResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("postgresql")
@RequiredArgsConstructor
public class AdminIpBlockService {

  private static final int DEFAULT_DURATION_MINUTES = 60;
  private static final int MAX_HISTORY_PAGE_SIZE = 100;
  private static final Instant MAX_POSTGRES_EXPIRATION = Instant.parse("+294276-12-31T23:59:59.999999Z");

  private final IpBlockRepository ipBlocks;
  private final Clock clock;
  private final ApplicationEventPublisher events;

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public AdminIpBlockHistoryResponse getHistory(OperatorRole actorRole, int page, int size) {
    requireAdministrator(actorRole);
    if (page < 0 || size < 1 || size > MAX_HISTORY_PAGE_SIZE) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 목록과 전체 건수는 같은 DB 스냅샷을 기준으로 읽는다.
    var result = ipBlocks.findHistory(PageRequest.of(page, size));
    return new AdminIpBlockHistoryResponse(result.getContent(), result.getNumber(), result.getSize(),
        result.getTotalElements(), result.getTotalPages());
  }

  @Transactional
  public AdminIpBlockResponse block(Long actorOperatorId, OperatorRole actorRole, AdminIpBlockRequest request) {
    // 운영자 권한과 사유를 확인하고 접속 IP와 동일한 규칙으로 단일 주소를 정규화한다.
    String reason = requireReason(actorRole, request.reason());
    String ipAddress = ClientIpResolver.normalizeAddress(request.ipAddress())
        .orElseThrow(() -> new ErrorException(ErrorCode.INVALID_REQUEST));
    long minutes = blockDurationMinutes(request.durationMinutes());

    // 동시 차단을 직렬화하고, 1시간 또는 지정된 기간을 잠금 획득 시각부터 계산한다.
    ipBlocks.lockAddressForCreation(ipAddress);
    Instant startedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
    // DB에서 저장 가능한 유한 시각을 계산할 수 있는지 확인한다.
    if (minutes > startedAt.until(MAX_POSTGRES_EXPIRATION, ChronoUnit.MINUTES)) {
      throw new ErrorException(ErrorCode.INVALID_IP_BLOCK_DURATION);
    }
    Instant expiresAt = startedAt.plus(minutes, ChronoUnit.MINUTES);
    var block = ipBlocks.insertUnlessActive(ipAddress, startedAt, expiresAt)
        .orElseThrow(() -> new ErrorException(ErrorCode.ADMIN_IP_BLOCK_ALREADY_ACTIVE));

    // 차단과 감사 이력을 같은 트랜잭션으로 커밋한다.
    ipBlocks.saveAudit(block, actorOperatorId, actorRole, AuditAction.BLOCK, reason, startedAt);
    // 커밋이 성공하면 해당 IP로 연결한 STOMP 탭을 폐기한다.
    events.publishEvent(new IpAddressBlocked(block.blockId(), ipAddress));
    return block;
  }

  @Transactional
  public AdminIpBlockResponse release(Long actorOperatorId, OperatorRole actorRole, long blockId, String reason) {
    String releaseReason = requireReason(actorRole, reason);

    // 행 잠금을 얻은 뒤 현재 시각을 읽고 활성 상태의 규칙만 해제한다.
    var previous = ipBlocks.lockForRelease(blockId)
        .orElseThrow(() -> new ErrorException(ErrorCode.ADMIN_IP_BLOCK_NOT_FOUND));
    Instant releasedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
    if (previous.releasedAt() != null || releasedAt.isBefore(previous.startedAt())
        || !releasedAt.isBefore(previous.expiresAt())) {
      throw new ErrorException(ErrorCode.ADMIN_IP_BLOCK_NOT_ACTIVE);
    }

    // 수동 해제 시각과 해제 감사 이력을 함께 커밋한다.
    var released = ipBlocks.release(blockId, releasedAt);
    ipBlocks.saveAudit(released, actorOperatorId, actorRole, AuditAction.RELEASE, releaseReason, releasedAt);
    return released;
  }

  private static String requireReason(OperatorRole actorRole, String reason) {
    requireAdministrator(actorRole);
    if (reason == null || reason.isBlank()) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    return reason.strip();
  }

  private static void requireAdministrator(OperatorRole actorRole) {
    if (actorRole != OperatorRole.ADMIN) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }
  }

  private static long blockDurationMinutes(BigDecimal requestedMinutes) {
    if (requestedMinutes == null) {
      return DEFAULT_DURATION_MINUTES;
    }

    // 관리자가 지정한 기간은 양의 정수 분으로 해석한다.
    long minutes;
    try {
      minutes = requestedMinutes.longValueExact();
    } catch (ArithmeticException invalidMinutes) {
      throw new ErrorException(ErrorCode.INVALID_IP_BLOCK_DURATION);
    }
    if (minutes < 1) {
      throw new ErrorException(ErrorCode.INVALID_IP_BLOCK_DURATION);
    }
    return minutes;
  }
}
