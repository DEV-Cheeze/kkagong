package kkagong.be.domain.guest.oauth;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.oauth.GoogleOidcClient.VerifiedAccount;
import kkagong.be.domain.guest.service.GuestService.RegisteredGuest;
import kkagong.be.domain.guest.service.SessionTokenGenerator;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "kkagong.oauth.google", name = "enabled", havingValue = "true")
class GoogleSignupFlow {

  static final Duration TICKET_TTL = Duration.ofMinutes(5);

  private final SessionTokenGenerator tokens;
  private final GoogleGuestSignupService signups;
  private final Cache<String, PendingSignup> pending = Caffeine.newBuilder()
      .expireAfterWrite(TICKET_TTL).maximumSize(4096).build();

  String start(VerifiedAccount account) {
    // 콜백에서 검증한 계정을 일회용 쿠키의 해시와 함께 서버에 보관한다.
    String ticket = tokens.generate();
    pending.put(tokens.hashForLookup(ticket), new PendingSignup(account, new AtomicBoolean()));
    return ticket;
  }

  RegisteredGuest complete(String ticket, GuestSignUpRequest request) {
    if (ticket == null || ticket.isBlank()) {
      throw new ErrorException(ErrorCode.INVALID_GOOGLE_SIGNUP_REQUEST);
    }
    String hash = tokens.hashForLookup(ticket);
    var signup = pending.getIfPresent(hash);
    // 같은 가입 요청이 동시에 들어와도 한 건만 DB 저장으로 진행한다.
    if (signup == null || !signup.inProgress().compareAndSet(false, true)) {
      throw new ErrorException(ErrorCode.INVALID_GOOGLE_SIGNUP_REQUEST);
    }
    RegisteredGuest registered;
    try {
      registered = signups.signup(request, signup.account());
    } catch (RuntimeException exception) {
      // 롤백된 요청은 원래 기한 안에 재시도할 수 있다.
      signup.inProgress().set(false);
      throw exception;
    }
    // 커밋된 가입의 증표는 같은 값을 다시 보내도 사용할 수 없게 제거한다.
    pending.invalidate(hash);
    return registered;
  }

  private record PendingSignup(VerifiedAccount account, AtomicBoolean inProgress) {
  }
}
