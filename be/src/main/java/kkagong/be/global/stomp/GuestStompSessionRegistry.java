package kkagong.be.global.stomp;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import kkagong.be.global.stomp.event.FirstGuestSessionConnected;
import kkagong.be.global.stomp.event.LastGuestSessionDisconnected;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.simp.SimpAttributes;
import org.springframework.messaging.simp.SimpAttributesContextHolder;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

@Component
@RequiredArgsConstructor
@Slf4j
public class GuestStompSessionRegistry implements ChannelInterceptor {

  private static final Duration INACTIVITY_TIMEOUT = Duration.ofSeconds(60);
  private static final String DISCONNECTED_ATTRIBUTE =
      GuestStompSessionRegistry.class.getName() + ".disconnected";

  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final ConcurrentMap<Long, Map<String, SessionActivity>> sessionsByGuestId =
      new ConcurrentHashMap<>();

  @EventListener
  public void onConnected(SessionConnectedEvent event) {
    if (!(event.getUser() instanceof Authentication authentication)
        || !authentication.isAuthenticated()
        || !(authentication.getPrincipal() instanceof Long guestId)) {
      return;
    }
    String sessionId = SimpMessageHeaderAccessor.getSessionId(event.getMessage().getHeaders());
    SimpAttributes attributes = SimpAttributesContextHolder.getAttributes();
    if (sessionId == null || attributes == null) {
      return;
    }

    // 재접속보다 먼저 만료된 탭을 정리하고, 연결이 확정된 시각을 첫 정상 신호로 기록한다.
    sessionsByGuestId.compute(guestId, (id, sessions) -> {
      Instant now = clock.instant();
      Map<String, SessionActivity> activeSessions = sessions == null ? new ConcurrentHashMap<>() : sessions;
      expireSilentSessions(guestId, activeSessions, now);
      if (attributes.getAttribute(DISCONNECTED_ATTRIBUTE) == null) {
        boolean firstActiveSession = activeSessions.isEmpty();
        activeSessions.putIfAbsent(sessionId, new SessionActivity(attributes, now));
        if (firstActiveSession) {
          // CONNECTED 프레임 전 같은 게스트의 좌석과 방문 복구를 마친다.
          events.publishEvent(new FirstGuestSessionConnected(guestId));
        }
      }
      return activeSessions.isEmpty() ? null : activeSessions;
    });
  }

  public boolean hasActiveSession(long guestId, Instant now) {
    // 방 배정은 방 락을 보유하므로 세션 compute에 재진입하지 않고 유효한 탭을 읽는다.
    Map<String, SessionActivity> sessions = sessionsByGuestId.get(guestId);
    return sessions != null && sessions.values().stream()
        .anyMatch(activity -> now.isBefore(activity.lastSignalAt().plus(INACTIVITY_TIMEOUT)));
  }

  public void whileDisconnected(long guestId, Runnable action) {
    // 유예 만료와 재접속을 같은 게스트 compute로 직렬화한다.
    sessionsByGuestId.compute(guestId, (id, sessions) -> {
      if (sessions == null) {
        action.run();
      }
      return sessions;
    });
  }

  @Override
  public Message<?> preSend(Message<?> message, MessageChannel channel) {
    MessageHeaders headers = message.getHeaders();
    SimpMessageType type = SimpMessageHeaderAccessor.getMessageType(headers);
    if (type != SimpMessageType.HEARTBEAT && type != SimpMessageType.MESSAGE
        && type != SimpMessageType.SUBSCRIBE && type != SimpMessageType.UNSUBSCRIBE) {
      return message;
    }
    if (!(SimpMessageHeaderAccessor.getUser(headers) instanceof Authentication authentication)
        || !authentication.isAuthenticated()
        || !(authentication.getPrincipal() instanceof Long guestId)) {
      return message;
    }
    String sessionId = SimpMessageHeaderAccessor.getSessionId(headers);
    if (sessionId == null) {
      return message;
    }

    AtomicBoolean signalRecorded = new AtomicBoolean();
    // 인가된 수신 프레임만 기록한다. 마감 이후 도착한 신호로 예전 세션을 되살리지 않는다.
    sessionsByGuestId.computeIfPresent(guestId, (id, sessions) -> {
      Instant now = clock.instant();
      expireSilentSessions(guestId, sessions, now);
      SessionActivity activity = sessions.get(sessionId);
      if (activity != null) {
        sessions.put(sessionId, new SessionActivity(activity.attributes(), now));
        signalRecorded.set(true);
      }
      return sessions.isEmpty() ? null : sessions;
    });
    if (!signalRecorded.get()) {
      throw new AccessDeniedException("만료된 STOMP 연결입니다. 다시 연결해 주세요.");
    }
    return message;
  }

  @Scheduled(fixedDelay = 1_000, scheduler = "stompHeartbeatTaskScheduler")
  public void expireInactiveSessions() {
    Instant now = clock.instant();
    for (Long guestId : sessionsByGuestId.keySet()) {
      expireInactiveSessions(guestId, now);
    }
  }

  public void expireInactiveSessions(long guestId, Instant now) {
    // 신호 갱신과 같은 게스트별 compute에서 만료를 확인하고 단절 이벤트 처리를 끝낸다.
    sessionsByGuestId.computeIfPresent(guestId, (id, sessions) -> {
      expireSilentSessions(guestId, sessions, now);
      return sessions.isEmpty() ? null : sessions;
    });
  }

  @EventListener
  public void onDisconnected(SessionDisconnectEvent event) {
    if (!(event.getUser() instanceof Authentication authentication)
        || !authentication.isAuthenticated()
        || !(authentication.getPrincipal() instanceof Long guestId)) {
      return;
    }
    SimpAttributes attributes = SimpAttributesContextHolder.getAttributes();
    String sessionId = event.getSessionId();

    // 소켓 종료 전에 이미 무응답 마감을 넘긴 탭을 먼저 정리한다.
    sessionsByGuestId.compute(guestId, (id, sessions) -> {
      if (attributes != null) {
        attributes.setAttribute(DISCONNECTED_ATTRIBUTE, true);
      }
      if (sessions == null) {
        return null;
      }
      Instant now = clock.instant();
      expireSilentSessions(guestId, sessions, now);
      if (sessions.remove(sessionId) != null && sessions.isEmpty()) {
        publishLastDisconnect(guestId, now);
      }
      return sessions.isEmpty() ? null : sessions;
    });
  }

  private void expireSilentSessions(long guestId, Map<String, SessionActivity> sessions, Instant now) {
    Instant lastDeadline = null;
    var iterator = sessions.values().iterator();
    while (iterator.hasNext()) {
      SessionActivity activity = iterator.next();
      Instant deadline = activity.lastSignalAt().plus(INACTIVITY_TIMEOUT);
      if (!now.isBefore(deadline)) {
        activity.attributes().setAttribute(DISCONNECTED_ATTRIBUTE, true);
        iterator.remove();
        if (lastDeadline == null || lastDeadline.isBefore(deadline)) {
          lastDeadline = deadline;
        }
      }
    }
    // 여러 탭이 한 검사에서 만료되면 실제 마지막 탭의 마감을 단절 시각으로 사용한다.
    if (lastDeadline != null && sessions.isEmpty()) {
      publishLastDisconnect(guestId, lastDeadline);
    }
  }

  private void publishLastDisconnect(long guestId, Instant disconnectedAt) {
    // 동일 게스트의 재접속 등록이 앞서지 않도록 세션을 정리하는 compute 안에서 발행한다.
    log.debug("게스트의 마지막 STOMP 세션 종료. guestId={}, disconnectedAt={}", guestId, disconnectedAt);
    try {
      events.publishEvent(new LastGuestSessionDisconnected(guestId, disconnectedAt));
    } catch (RuntimeException e) {
      // 후속 이벤트 처리 중 실패하더라도 종료된 세션의 등록은 정리한다.
      log.error("마지막 STOMP 세션 종료 이벤트 처리 실패. guestId={}", guestId, e);
    }
  }

  private record SessionActivity(SimpAttributes attributes, Instant lastSignalAt) {
  }
}
