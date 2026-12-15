package kkagong.be.domain.guest.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import kkagong.be.domain.guest.event.GuestVisitRecorded;
import kkagong.be.domain.guest.repository.GuestLastAccessIpRepository;
import kkagong.be.global.security.ClientIpResolver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Component
@Profile("postgresql")
@Slf4j
public class GuestLastAccessIpListener {

  private final Executor executor;
  private final GuestLastAccessIpRepository lastAccessIps;
  private final ClientIpResolver clientIpResolver;
  private final Counter queueRejected;
  private final Counter saveFailed;

  public GuestLastAccessIpListener(@Qualifier("guestAccessIpExecutor") Executor executor,
      GuestLastAccessIpRepository lastAccessIps, ClientIpResolver clientIpResolver,
      MeterRegistry meterRegistry) {
    this.executor = executor;
    this.lastAccessIps = lastAccessIps;
    this.clientIpResolver = clientIpResolver;
    this.queueRejected = meterRegistry.counter("guest.access.ip.dropped", "reason", "queue_rejected");
    this.saveFailed = meterRegistry.counter("guest.access.ip.dropped", "reason", "save_failed");
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onGuestVisitRecorded(GuestVisitRecorded visit) {
    // 접속이 커밋되면 요청 스레드에서 IP를 판정하고, 유효한 주소가 있을 때만 저장한다.
    if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes request)) {
      return;
    }
    String address = clientIpResolver.resolve(request.getRequest()).orElse(null);
    if (address == null) {
      return;
    }

    // 작업 스레드에는 접속 정보만 전달하고 요청 스레드는 응답 처리를 이어간다.
    try {
      executor.execute(() -> save(visit, address));
    } catch (RejectedExecutionException rejected) {
      // 큐 포화로 잃은 이벤트는 원본 IP 없이 건수만 기록한다.
      queueRejected.increment();
    }
  }

  private void save(GuestVisitRecorded visit, String address) {
    try {
      lastAccessIps.saveIfNewer(visit.guestId(), address, visit.collectedAt());
    } catch (RuntimeException failure) {
      // 별도 저장의 실패를 집계하고 원본 IP가 포함될 수 있는 예외 본문을 제외한다.
      saveFailed.increment();
      log.warn("마지막 접속 IP 저장 실패. guestId={}, errorType={}", visit.guestId(),
          failure.getClass().getSimpleName());
    }
  }
}
