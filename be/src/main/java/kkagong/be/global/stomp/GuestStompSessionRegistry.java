package kkagong.be.global.stomp;

import java.io.IOException;
import java.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import kkagong.be.domain.admin.event.IpAddressBlocked;
import kkagong.be.domain.admin.repository.IpBlockRepository;
import kkagong.be.domain.guest.repository.GuestSessionRepository;
import kkagong.be.domain.sanction.service.GuestRestrictionService;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.security.GuestAuthenticationFilter;
import kkagong.be.global.security.GuestIpBlockFilter;
import kkagong.be.global.security.GuestIpBlockFilter.StompClientIp;
import kkagong.be.global.stomp.event.FirstGuestSessionConnected;
import kkagong.be.global.stomp.event.LastGuestSessionDisconnected;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.simp.SimpAttributes;
import org.springframework.messaging.simp.SimpAttributesContextHolder;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.ExecutorChannelInterceptor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

@Component
@RequiredArgsConstructor
@Slf4j
public class GuestStompSessionRegistry implements ExecutorChannelInterceptor {

  private static final Duration INACTIVITY_TIMEOUT = Duration.ofSeconds(60);
  private static final String DISCONNECTED_ATTRIBUTE =
      GuestStompSessionRegistry.class.getName() + ".disconnected";
  private static final String REVOKED_ATTRIBUTE =
      GuestStompSessionRegistry.class.getName() + ".revoked";
  private static final CloseStatus IP_BLOCK_CLOSE_STATUS = CloseStatus.POLICY_VIOLATION.withReason("IP_BLOCKED");
  private static final CloseStatus RESTRICTION_CLOSE_STATUS =
      CloseStatus.POLICY_VIOLATION.withReason("FULL_SERVICE_RESTRICTED");
  private static final CloseStatus SESSION_INVALID_CLOSE_STATUS =
      CloseStatus.POLICY_VIOLATION.withReason("SESSION_INVALID");

  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final GuestSessionRepository guestSessionRepository;
  private final RoomSubscriptionInterceptor roomSubscriptions;
  private final Optional<IpBlockRepository> ipBlocks;
  private final GuestRestrictionService restrictions;
  private final ConcurrentMap<Long, Map<String, SessionActivity>> sessionsByGuestId =
      new ConcurrentHashMap<>();
  private final ConcurrentMap<Long, Map<String, WebSocketSession>> socketsByGuestId =
      new ConcurrentHashMap<>();
  private final ConcurrentMap<String, SocketAuthentication> authenticationBySessionId =
      new ConcurrentHashMap<>();
  private final Set<String> revokedSocketIds = ConcurrentHashMap.newKeySet();

  void registerSocket(WebSocketSession socket) {
    Long guestId = authenticatedGuestId(socket.getPrincipal());
    if (guestId == null) {
      return;
    }
    // 새 소켓 등록과 기존 소켓 폐기를 같은 게스트 락에서 처리한다.
    synchronized (restrictions.lockFor(guestId)) {
      registerAuthenticatedSocket(guestId, socket);
    }
  }

  private void registerAuthenticatedSocket(long guestId, WebSocketSession socket) {
    socketsByGuestId.compute(guestId, (id, sockets) -> {
      if (!socket.isOpen()) {
        return sockets;
      }
      Map<String, WebSocketSession> current = sockets == null ? new HashMap<>() : sockets;
      current.put(socket.getId(), socket);
      return current;
    });
    if (!socket.isOpen()) {
      return;
    }

    // 핸드셰이크가 통과한 뒤 전체 제한이 커밋된 경우에도 소켓의 STOMP 등록을 막는다.
    if (restrictions.isFullServiceRestricted(guestId)) {
      closeRestrictedSockets(guestId, candidate -> candidate == socket);
      return;
    }

    // 핸드셰이크 검사와 소켓 등록 사이에 차단이 커밋될 수 있어 등록한 소켓의 IP를 다시 확인한다.
    if (socket.getAttributes().get(GuestIpBlockFilter.CLIENT_IP_ATTRIBUTE) instanceof StompClientIp clientIp
        && ipBlocks.flatMap(blocks -> blocks.findActiveExpiration(clientIp.address(), clock.instant())).isPresent()) {
      List<WebSocketSession> revokedSockets = new ArrayList<>();
      markRevokedSockets(guestId, candidate -> candidate == socket, SocketRevocation.IP_BLOCKED, revokedSockets);
      closeRevokedSockets(revokedSockets, IP_BLOCK_CLOSE_STATUS);
      return;
    }

    // 핸드셰이크 뒤 세션이 삭제·폐기됐을 수 있으므로 이번 탭의 로그인 세션만 다시 확인한다.
    Long loginSessionId = (Long) socket.getAttributes().get(GuestAuthenticationFilter.GUEST_SESSION_ID_ATTRIBUTE);
    Optional<Instant> expiresAt = loginSessionId != null
        ? findSocketExpiration(loginSessionId).filter(expires -> clock.instant().isBefore(expires))
        : Optional.empty();
    if (expiresAt.isEmpty()) {
      List<WebSocketSession> revokedSockets = new ArrayList<>();
      markRevokedSockets(guestId, candidate -> candidate == socket, SocketRevocation.SESSION_INVALID, revokedSockets);
      closeRevokedSockets(revokedSockets, SESSION_INVALID_CLOSE_STATUS);
      return;
    }
    socketsByGuestId.computeIfPresent(guestId, (id, sockets) -> {
      if (sockets.get(socket.getId()) == socket && socket.isOpen()) {
        authenticationBySessionId.put(socket.getId(),
            new SocketAuthentication(guestId, loginSessionId, expiresAt.get()));
      }
      return sockets;
    });
  }

  void unregisterSocket(WebSocketSession socket) {
    Long guestId = authenticatedGuestId(socket.getPrincipal());
    if (guestId != null) {
      socketsByGuestId.computeIfPresent(guestId, (id, sockets) -> {
        sockets.remove(socket.getId());
        return sockets.isEmpty() ? null : sockets;
      });
    }
    authenticationBySessionId.remove(socket.getId());
    revokedSocketIds.remove(socket.getId());
  }

  public void revokeGuest(long guestId) {
    List<WebSocketSession> revokedSockets = new ArrayList<>();
    // CONNECT 이전의 소켓까지 먼저 무효화해 새 STOMP 등록과 전송을 차단한다.
    markRevokedSockets(guestId, socket -> true, SocketRevocation.GUEST_DELETED, revokedSockets);
    sessionsByGuestId.compute(guestId, (id, sessions) -> {
      if (sessions != null) {
        sessions.forEach((sessionId, activity) -> {
          activity.attributes().setAttribute(REVOKED_ATTRIBUTE, SocketRevocation.GUEST_DELETED);
          roomSubscriptions.removeSubscriptions(sessionId);
        });
      }
      return null;
    });
    closeRevokedSockets(revokedSockets, CloseStatus.POLICY_VIOLATION);
  }

  public void closeForFullServiceRestriction(long guestId) {
    closeRestrictedSockets(guestId, socket -> true);
  }

  private void closeRestrictedSockets(long guestId, Predicate<WebSocketSession> matches) {
    // 큐에 들어간 프레임부터 무효화하고 소켓을 종료해 브로커의 구독도 해제한다.
    List<WebSocketSession> revokedSockets = new ArrayList<>();
    markRevokedSockets(guestId, matches, SocketRevocation.FULL_SERVICE_RESTRICTED, revokedSockets);
    closeRevokedSockets(revokedSockets, RESTRICTION_CLOSE_STATUS);
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onIpAddressBlocked(IpAddressBlocked event) {
    List<WebSocketSession> revokedSockets = new ArrayList<>();
    // 같은 IP에서 이 차단 규칙을 확인하기 전에 연결된 탭만 종료한다.
    for (Long guestId : socketsByGuestId.keySet()) {
      markRevokedSockets(guestId,
          socket -> socket.getAttributes().get(GuestIpBlockFilter.CLIENT_IP_ATTRIBUTE) instanceof StompClientIp clientIp
              && event.ipAddress().equals(clientIp.address()) && clientIp.latestBlockId() < event.blockId(),
          SocketRevocation.IP_BLOCKED, revokedSockets);
    }
    closeRevokedSockets(revokedSockets, IP_BLOCK_CLOSE_STATUS);
  }

  private void markRevokedSockets(long guestId, Predicate<WebSocketSession> matches,
      SocketRevocation revocation, List<WebSocketSession> revokedSockets) {
    // 등록과 같은 게스트별 compute에서 권한을 제거해 대기 중인 프레임과 새 인증 등록을 막는다.
    socketsByGuestId.computeIfPresent(guestId, (id, sockets) -> {
      sockets.values().removeIf(socket -> {
        if (!matches.test(socket)) {
          return false;
        }
        socket.getAttributes().put(REVOKED_ATTRIBUTE, revocation);
        revokedSocketIds.add(socket.getId());
        authenticationBySessionId.remove(socket.getId());
        revokedSockets.add(socket);
        return true;
      });
      return sockets.isEmpty() ? null : sockets;
    });
  }

  private void closeRevokedSockets(List<WebSocketSession> revokedSockets, CloseStatus status) {
    // 맵 락을 푼 뒤 소켓을 닫는다. 종료 콜백이 브로커의 개인 구독도 정리한다.
    for (WebSocketSession socket : revokedSockets) {
      roomSubscriptions.removeSubscriptions(socket.getId());
      try {
        if (socket.isOpen()) {
          socket.close(status);
        }
      } catch (IOException | RuntimeException e) {
        log.warn("폐기된 STOMP 소켓 종료 실패. guestId={}, sessionId={}",
            authenticatedGuestId(socket.getPrincipal()), socket.getId(), e);
      }
    }
  }

  boolean isRevokedSocket(String sessionId) {
    return sessionId != null && revokedSocketIds.contains(sessionId);
  }

  boolean hasValidSocketAuthentication(String sessionId) {
    if (sessionId == null) {
      return false;
    }
    SocketAuthentication authentication = authenticationBySessionId.get(sessionId);
    if (authentication == null) {
      return false;
    }
    Instant now = clock.instant();
    if (now.isBefore(authentication.expiresAt())) {
      return true;
    }

    // 캐시 마감에 도달하면 같은 로그인 세션의 재방문 갱신을 확인한다. 소켓 종료는 정기 검사에서 처리한다.
    try {
      findSocketExpiration(authentication.loginSessionId())
          .filter(expiresAt -> clock.instant().isBefore(expiresAt))
          .ifPresent(expiresAt -> updateExpiration(sessionId, authentication, expiresAt));
    } catch (DataAccessException exception) {
      log.warn("STOMP 인증 만료 시각 확인 실패. guestId={}", authentication.guestId(), exception);
    }
    SocketAuthentication current = authenticationBySessionId.get(sessionId);
    return current != null && clock.instant().isBefore(current.expiresAt());
  }

  private Optional<Instant> findSocketExpiration(long loginSessionId) {
    return guestSessionRepository.findSocketExpirations(List.of(loginSessionId)).stream()
        .map(GuestSessionRepository.SocketExpiration::getExpiresAt)
        .findFirst();
  }

  @Scheduled(fixedDelay = 1_000, scheduler = "stompAuthenticationTaskScheduler")
  public void refreshSocketAuthentications() {
    Map<String, SocketAuthentication> observed = new HashMap<>(authenticationBySessionId);
    if (observed.isEmpty()) {
      return;
    }

    // 프레임이 없는 탭도 검사한다. 여러 탭이 공유하는 로그인 세션은 한 번만 조회한다.
    Instant now = clock.instant();
    Set<Long> loginSessionIds = new HashSet<>();
    observed.values().forEach(authentication -> loginSessionIds.add(authentication.loginSessionId()));
    Map<Long, Instant> expirations = new HashMap<>();
    try {
      guestSessionRepository.findSocketExpirations(loginSessionIds)
          .forEach(row -> expirations.put(row.getSessionId(), row.getExpiresAt()));
    } catch (DataAccessException exception) {
      log.warn("연결 중인 STOMP 로그인 세션 확인 실패", exception);
      return;
    }

    Map<Long, Map<String, SocketAuthentication>> invalidByGuest = new HashMap<>();
    observed.forEach((socketId, authentication) -> {
      Instant expiresAt = expirations.get(authentication.loginSessionId());
      if (expiresAt != null && now.isBefore(expiresAt)) {
        updateExpiration(socketId, authentication, expiresAt);
      } else {
        invalidByGuest.computeIfAbsent(authentication.guestId(), id -> new HashMap<>())
            .put(socketId, authentication);
      }
    });

    // 검사 도중 갱신된 인증이나 새로 연결한 탭은 건드리지 않고 무효 세션의 탭과 구독만 정리한다.
    List<WebSocketSession> revokedSockets = new ArrayList<>();
    invalidByGuest.forEach((guestId, invalidSockets) -> {
      markRevokedSockets(guestId, socket -> {
        SocketAuthentication authentication = invalidSockets.get(socket.getId());
        return authentication != null && authenticationBySessionId.remove(socket.getId(), authentication);
      }, SocketRevocation.SESSION_INVALID, revokedSockets);
    });
    closeRevokedSockets(revokedSockets, SESSION_INVALID_CLOSE_STATUS);
  }

  private void updateExpiration(String socketId, SocketAuthentication observed, Instant expiresAt) {
    if (!expiresAt.equals(observed.expiresAt())) {
      authenticationBySessionId.replace(socketId, observed,
          new SocketAuthentication(observed.guestId(), observed.loginSessionId(), expiresAt));
    }
  }

  public boolean isCurrentSessionRevoked() {
    SimpAttributes attributes = SimpAttributesContextHolder.getAttributes();
    return attributes != null && attributes.getAttribute(REVOKED_ATTRIBUTE) != null;
  }

  static boolean isRevoked(MessageHeaders headers) {
    Map<String, Object> attributes = SimpMessageHeaderAccessor.getSessionAttributes(headers);
    return attributes != null && attributes.containsKey(REVOKED_ATTRIBUTE);
  }

  private static Long authenticatedGuestId(Principal principal) {
    if (principal instanceof Authentication authentication && authentication.isAuthenticated()
        && authentication.getPrincipal() instanceof Long guestId) {
      return guestId;
    }
    return null;
  }

  @EventListener
  public void onConnected(SessionConnectedEvent event) {
    Long guestId = authenticatedGuestId(event.getUser());
    if (guestId == null) {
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
      if (attributes.getAttribute(DISCONNECTED_ATTRIBUTE) == null
          && attributes.getAttribute(REVOKED_ATTRIBUTE) == null) {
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
        .anyMatch(activity -> activity.isActiveAt(now));
  }

  public long activeSessionCount() {
    Instant now = clock.instant();
    return sessionsByGuestId.values().stream()
        .flatMap(sessions -> sessions.values().stream())
        .filter(activity -> activity.isActiveAt(now))
        .count();
  }

  public long connectedGuestCount(Instant now) {
    // 유효한 탭이 하나라도 있는 게스트를 세고, 인증 만료 시각은 메모리에서 읽는다.
    return sessionsByGuestId.values().stream()
        .filter(sessions -> sessions.entrySet().stream().anyMatch(session -> {
          SocketAuthentication authentication = authenticationBySessionId.get(session.getKey());
          return session.getValue().isActiveAt(now) && authentication != null
              && now.isBefore(authentication.expiresAt());
        }))
        .count();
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
    if (type != SimpMessageType.DISCONNECT && isRevoked(headers)) {
      throw new AccessDeniedException("폐기된 STOMP 연결입니다.");
    }
    if (type != SimpMessageType.CONNECT && type != SimpMessageType.HEARTBEAT
        && type != SimpMessageType.MESSAGE && type != SimpMessageType.SUBSCRIBE
        && type != SimpMessageType.UNSUBSCRIBE) {
      return message;
    }
    Long guestId = authenticatedGuestId(SimpMessageHeaderAccessor.getUser(headers));
    if (guestId == null) {
      return message;
    }
    String sessionId = SimpMessageHeaderAccessor.getSessionId(headers);
    if (sessionId == null) {
      return message;
    }
    // 만료된 인증의 프레임은 브로커에 넘기거나 정상 신호로 기록하기 전에 거부한다.
    if (!hasValidSocketAuthentication(sessionId)) {
      throw new AccessDeniedException("STOMP 게스트 인증이 만료되었습니다.");
    }
    // 기존 탭의 종료 처리가 대기 중이어도 새 연결·구독·메시지 전송은 허용하지 않는다.
    if ((type == SimpMessageType.CONNECT || type == SimpMessageType.SUBSCRIBE || type == SimpMessageType.MESSAGE)
        && restrictions.isFullServiceRestricted(guestId)) {
      throw new AccessDeniedException(ErrorCode.FULL_SERVICE_RESTRICTED.getMessage());
    }
    if (type == SimpMessageType.CONNECT) {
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

  @Override
  public Message<?> beforeHandle(Message<?> message, MessageChannel channel, MessageHandler handler) {
    MessageHeaders headers = message.getHeaders();
    SimpMessageType type = SimpMessageHeaderAccessor.getMessageType(headers);
    if (type != SimpMessageType.DISCONNECT && isRevoked(headers)) {
      return null;
    }
    // 수신 큐에서 기다리는 동안 만료 시각에 도달한 구독과 전송도 처리하지 않는다.
    if ((type == SimpMessageType.SUBSCRIBE || type == SimpMessageType.MESSAGE)
        && !hasValidSocketAuthentication(SimpMessageHeaderAccessor.getSessionId(headers))) {
      return null;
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
    Long guestId = authenticatedGuestId(event.getUser());
    if (guestId == null) {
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
      // 삭제와 전체 제한은 각각의 커밋 후 처리에서 상태를 다룬다. IP 차단은 일반 단절을 적용한다.
      SessionActivity closing = sessions.get(sessionId);
      if (closing != null && closing.skipsDisconnectRecovery()) {
        sessions.remove(sessionId);
        return sessions.isEmpty() ? null : sessions;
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
      if (activity.skipsDisconnectRecovery()) {
        iterator.remove();
        continue;
      }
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

    boolean isActiveAt(Instant now) {
      return attributes.getAttribute(REVOKED_ATTRIBUTE) == null
          && now.isBefore(lastSignalAt.plus(INACTIVITY_TIMEOUT));
    }

    boolean skipsDisconnectRecovery() {
      Object revocation = attributes.getAttribute(REVOKED_ATTRIBUTE);
      return revocation == SocketRevocation.GUEST_DELETED || revocation == SocketRevocation.FULL_SERVICE_RESTRICTED;
    }
  }

  private record SocketAuthentication(long guestId, long loginSessionId, Instant expiresAt) {
  }

  private enum SocketRevocation {
    GUEST_DELETED,
    FULL_SERVICE_RESTRICTED,
    IP_BLOCKED,
    SESSION_INVALID
  }
}
