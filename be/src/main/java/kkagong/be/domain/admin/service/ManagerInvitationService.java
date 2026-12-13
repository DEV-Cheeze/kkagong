package kkagong.be.domain.admin.service;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import kkagong.be.domain.admin.dto.request.ManagerInvitationAcceptRequest;
import kkagong.be.domain.admin.dto.response.ManagerInvitationResponse;
import kkagong.be.domain.admin.entity.ManagerInvitation;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.ManagerInvitationRepository;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.guest.service.SessionTokenGenerator;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ManagerInvitationService {

  private static final Duration INVITATION_LIFETIME = Duration.ofMinutes(15);
  private static final int CODE_LENGTH = 64;
  private static final int MAX_LOGIN_ID_LENGTH = 128;
  private static final int MAX_PASSWORD_BYTES = 72;
  private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";

  private final GuestRepository guests;
  private final OperatorAccountRepository operatorAccounts;
  private final ManagerInvitationRepository invitations;
  private final SessionTokenGenerator tokens;
  private final PasswordEncoder passwordEncoder;
  private final Clock clock;

  @Transactional
  public ManagerInvitationResponse issue(Long issuerId, OperatorRole issuerRole, Long guestId) {
    if (issuerRole != OperatorRole.ADMIN) {
      throw new ErrorException(ErrorCode.FORBIDDEN);
    }

    // 역할 변경, 발급, 수락, 게스트 삭제가 모두 같은 게스트 행을 먼저 잠근다.
    guests.lockGuestForUpdate(guestId)
        .orElseThrow(() -> new ErrorException(ErrorCode.ADMIN_TARGET_GUEST_NOT_FOUND));
    OperatorAccount manager = findPendingManager(guestId)
        .orElseThrow(() -> new ErrorException(ErrorCode.MANAGER_INVITATION_UNAVAILABLE));

    // 운영 계정당 초대 하나를 저장해 재발급이 커밋되면 이전 코드가 무효가 된다.
    Instant issuedAt = clock.instant();
    Instant expiresAt = issuedAt.plus(INVITATION_LIFETIME);
    String code = tokens.generate();
    invitations.save(new ManagerInvitation(manager.getOperatorId(), issuerId,
        tokens.hashForLookup(code), manager.getSessionVersion(), issuedAt, expiresAt));
    return new ManagerInvitationResponse(code, expiresAt);
  }

  @Transactional
  public void accept(Long guestId, ManagerInvitationAcceptRequest request) {
    validateCredentials(request);
    if (request.code() == null || request.code().length() != CODE_LENGTH) {
      throw new ErrorException(ErrorCode.MANAGER_INVITATION_INVALID);
    }

    // 잠금 대기 중 삭제나 만료가 있었는지 확인하고 현재 매니저 권한을 다시 읽는다.
    guests.lockGuestForUpdate(guestId)
        .orElseThrow(() -> new ErrorException(ErrorCode.UNAUTHORIZED));
    LocalDateTime now = LocalDateTime.now();
    guests.findExpiresAtByGuestId(guestId)
        .filter(expiresAt -> expiresAt.isAfter(now))
        .orElseThrow(() -> new ErrorException(ErrorCode.EXPIRED_TOKEN));
    OperatorAccount manager = findPendingManager(guestId)
        .orElseThrow(() -> new ErrorException(ErrorCode.MANAGER_INVITATION_INVALID));

    // 인증된 게스트의 운영 계정에 발급된 코드만 조회한다.
    ManagerInvitation invitation = invitations.findByOperatorIdAndCodeHash(
            manager.getOperatorId(), tokens.hashForLookup(request.code()))
        .orElseThrow(() -> new ErrorException(ErrorCode.MANAGER_INVITATION_INVALID));
    invitation.consume(manager.getSessionVersion(), clock.instant());
    manager.registerManagerCredentials(request.loginId(), passwordEncoder.encode(request.password()));

    // 로그인 ID 중복으로 저장이 실패하면 코드 사용 처리도 같은 트랜잭션에서 롤백한다.
    try {
      operatorAccounts.flush();
    } catch (DataIntegrityViolationException e) {
      if (e.getMostSpecificCause() instanceof SQLException sql
          && UNIQUE_VIOLATION_SQL_STATE.equals(sql.getSQLState())) {
        throw new ErrorException(ErrorCode.OPERATOR_LOGIN_ID_IN_USE, e);
      }
      throw e;
    }
  }

  private Optional<OperatorAccount> findPendingManager(Long guestId) {
    return operatorAccounts.findByGuestId(guestId)
        .filter(OperatorAccount::canRegisterManagerCredentials);
  }

  private void validateCredentials(ManagerInvitationAcceptRequest request) {
    // 인증 정보가 공통 DTO 검증 로그에 남지 않도록 여기서 입력값을 검사한다.
    String loginId = request.loginId();
    String password = request.password();
    if (loginId == null || loginId.isBlank() || loginId.length() > MAX_LOGIN_ID_LENGTH
        || password == null || password.isBlank() || password.length() > MAX_PASSWORD_BYTES
        || password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
  }
}
