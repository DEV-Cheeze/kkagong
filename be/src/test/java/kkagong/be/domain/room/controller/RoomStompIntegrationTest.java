package kkagong.be.domain.room.controller;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.longThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import io.micrometer.core.instrument.MeterRegistry;
import java.lang.reflect.Type;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongPredicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import kkagong.be.domain.admin.dto.request.AdminGuestSanctionRequest;
import kkagong.be.domain.admin.dto.response.AdminGuestSanctionResponse;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.admin.service.AdminGuestSanctionService;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.service.ChunkWriter;
import kkagong.be.domain.guest.service.FocusSettlementScheduler;
import kkagong.be.domain.guest.service.FocusSettlementService;
import kkagong.be.domain.guest.service.FocusSummaryService;
import kkagong.be.domain.guest.service.GuestDeletionService;
import kkagong.be.domain.guest.service.GuestSessionRecoveryService;
import kkagong.be.domain.guest.service.GuestSettingService;
import kkagong.be.domain.guest.service.InMemoryVisitStore;
import kkagong.be.domain.room.service.RoomService;
import kkagong.be.domain.sanction.enums.GuestSanctionType;
import kkagong.be.domain.timer.entity.TimerDurations;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.room.Room;
import kkagong.be.global.room.RoomFactory;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.room.RoomParticipant;
import kkagong.be.global.room.RoomSettings;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import kkagong.be.global.stomp.event.LastGuestSessionDisconnected;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.AfterReturningAdvice;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.SimpAttributesContextHolder;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.simp.user.SimpUser;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.messaging.support.AbstractMessageChannel;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.ExecutorSubscribableChannel;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.show-sql=false",
    "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = Replace.ANY)
@ActiveProfiles("test")
@Import(RoomStompIntegrationTest.FixedClockConfig.class)
// 고정 시각을 변경하는 사이 백그라운드 검사가 먼저 실행되지 않도록 만료 검사는 테스트에서 직접 호출한다.
@MockitoBean(name = "stompHeartbeatTaskScheduler", types = TaskScheduler.class, enforceOverride = true)
class RoomStompIntegrationTest {

  private static final String JOIN_DESTINATION = "/app/rooms/join";
  private static final String ASSIGNMENT_SUBSCRIPTION = "/user/queue/room-assigned";
  private static final String MEMBERSHIP_SUBSCRIPTION = "/user/queue/room-membership";
  private static final String ROOM_MEMBERSHIP_URL = "/api/v1/rooms/me";
  private static final String ROOM_SEAT_URL = ROOM_MEMBERSHIP_URL + "/seat";
  private static final String DISPLAY_SETTINGS_URL = "/api/v1/guests/me/display-settings";
  private static final String PROFILE_URL = "/api/v1/guests/me/profile";
  private static final String TIMER_SETTINGS_URL = "/api/v1/guests/me/timer-settings";
  private static final String TIMER_URL = "/api/v1/timer";
  private static final String TODOS_URL = "/api/v1/todos";
  private static final String FOCUS_SUMMARY_URL = "/api/v1/guests/me/focus-summary";
  private static final String INQUIRIES_URL = "/api/v1/inquiries";
  private static final Instant NOW = Instant.parse("2026-12-07T00:00:00Z");
  private static final LocalDate SEOUL_TODAY = LocalDate.ofInstant(NOW, ZoneId.of("Asia/Seoul"));

  private final HttpClient http = HttpClient.newHttpClient();
  private final WebSocketStompClient stomp = new WebSocketStompClient(new StandardWebSocketClient());
  private final List<StompSession> sessions = new ArrayList<>();
  private final List<Long> guestIdsWithFixtures = new ArrayList<>();
  private final List<DailyFocusId> focusIdsWithFixtures = new ArrayList<>();
  private long nextOfflineGuestId = 10_000L;

  @LocalServerPort
  private int port;

  @Autowired
  private ObjectMapper objectMapper;

  @Autowired
  private ConfigurableApplicationContext applicationContext;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Autowired
  private GuestSettingService guestSettingService;

  @MockitoSpyBean
  private RoomManager roomManager;

  @Autowired
  private SimpUserRegistry userRegistry;

  @Autowired
  private GuestStompSessionRegistry sessionRegistry;

  @Autowired
  private HandledDisconnectProbe disconnectProbe;

  @Autowired
  private GuestSessionRecoveryService recoveryService;

  @Autowired
  private SimpMessagingTemplate messagingTemplate;

  @Autowired
  private SimpleBrokerMessageHandler simpleBroker;

  @Autowired
  @Qualifier("brokerChannel")
  private AbstractMessageChannel brokerChannel;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @Autowired
  @Qualifier("clientInboundChannel")
  private ExecutorSubscribableChannel inboundChannel;

  @Autowired
  private InMemoryTimerStore timerStore;

  @Autowired
  private MeterRegistry meterRegistry;

  @MockitoSpyBean(name = "taskScheduler")
  private TaskScheduler timerTaskScheduler;

  @Autowired
  private FocusSettlementService focusSettlementService;

  @MockitoSpyBean
  private FocusSettlementScheduler focusSettlementScheduler;

  @MockitoSpyBean
  private FocusSummaryService focusSummaryService;

  @Autowired
  private InMemoryVisitStore visitStore;

  @Autowired
  private GuestDeletionService guestDeletionService;

  @Autowired
  private AdminGuestSanctionService sanctionService;

  @Autowired
  private OperatorAccountRepository operatorAccounts;

  @MockitoSpyBean
  private ChunkWriter chunkWriter;

  @Autowired
  private RoomTestClock roomTestClock;

  @MockitoSpyBean
  private RoomService roomService;

  @MockitoSpyBean
  private RoomFactory roomFactory;

  @BeforeEach
  void resetTestClock() {
    roomTestClock.set(NOW);
  }

  @AfterEach
  void disconnectSessionsAndRemoveFixtures() {
    try {
      try {
        sessions.stream().filter(StompSession::isConnected)
            .forEach(RoomStompIntegrationTest::disconnectIfOpen);
      } finally {
        stomp.stop();
        http.close();
      }
    } finally {
      disconnectProbe.clear();
      guestIdsWithFixtures.forEach(roomManager::removeParticipation);
      focusIdsWithFixtures.forEach(id -> {
        // 미정산분을 조회한 타이머도 고정 시각까지 정산해 종료 훅의 저장 대상에 다시 들어가지 않게 한다.
        focusSettlementService.settle(id.getGuestId(), NOW);
        visitStore.removePendingWritesById(id);
      });
      // 서버 전체의 실행 수를 집계하므로 다음 테스트 전에 해당 타이머를 정리한다.
      focusIdsWithFixtures.stream().map(DailyFocusId::getGuestId).distinct()
          .forEach(guestId -> timerStore.clearGuest(guestId, () -> {}));
    }
  }

  private static void disconnectIfOpen(StompSession session) {
    try {
      session.disconnect();
    } catch (MessageDeliveryException exception) {
      // isConnected() 검사 뒤 Tomcat이 소켓을 닫았으면 추가 종료가 필요 없다.
      if (!(exception.getCause() instanceof IllegalStateException cause)
          || !"Message will not be sent because the WebSocket session has been closed".equals(cause.getMessage())) {
        throw exception;
      }
    }
  }

  @Test
  void deletesBothTabsAndStudyStateOnlyAfterCommit() throws Exception {
    GuestSession guest = signUp("자료삭제커밋");
    StompSession firstTab = joinRoom(guest).session;
    StompSession secondTab = openSession(guest);
    awaitConnectedTabs(guest, 2);
    RoomParticipant seat = roomManager.findParticipation(guest.guestId()).orElseThrow();
    BlockingQueue<SessionDisconnectEvent> disconnects = observeHandledDisconnects(guest);
    BlockingQueue<Runnable> endCallbacks = new LinkedBlockingQueue<>();
    ScheduledFuture<?> reservation = holdInitialFocusEnd(endCallbacks);
    TimerState running = startFocus(guest);
    Runnable oldEnd = endCallbacks.poll();
    assertThat(oldEnd).isNotNull();

    Instant settledAt = NOW.plusSeconds(45);
    roomTestClock.set(settledAt);
    TimerState settled = focusSettlementService.settle(guest.guestId(), settledAt).orElseThrow();
    DailyFocusId focusId = new DailyFocusId(guest.guestId(), SEOUL_TODAY);
    assertFocusTotals(guest, 45_000L);
    visitStore.recordRetryableFailure(focusId, settledAt, OptionalLong.of(45_000L));

    Runnable assertRetained = () -> {
      assertThat(firstTab.isConnected()).isTrue();
      assertThat(secondTab.isConnected()).isTrue();
      assertThat(roomManager.findParticipation(guest.guestId())).contains(seat);
      assertThat(timerStore.find(guest.guestId())).contains(settled);
      assertThat(visitStore.findVisitByGuestId(guest.guestId())).isEqualTo(45_000L);
      assertThat(visitStore.findDailyFocusByKey(focusId)).isEqualTo(45_000L);
      assertThat(visitStore.pendingWritesGuestIds()).contains(focusId);
      assertThat(visitStore.findAllRetryIds()).contains(focusId);
      verify(reservation, never()).cancel(false);
    };

    TransactionTemplate transaction = new TransactionTemplate(transactionManager);
    transaction.executeWithoutResult(status -> {
      deleteGuestInH2(guest.guestId());
      assertRetained.run();
      status.setRollbackOnly();
    });
    assertRetained.run();
    awaitSubscriptionProbe(firstTab);
    awaitSubscriptionProbe(secondTab);

    transaction.executeWithoutResult(status -> {
      deleteGuestInH2(guest.guestId());
      assertRetained.run();
    });

    await("삭제 커밋 후 두 소켓 종료").atMost(5, SECONDS).untilAsserted(() -> {
      assertThat(firstTab.isConnected()).isFalse();
      assertThat(secondTab.isConnected()).isFalse();
      assertThat(disconnects.stream().map(SessionDisconnectEvent::getSessionId).distinct().toList())
          .hasSize(2);
      assertThat(userRegistry.getUser(Long.toString(guest.guestId()))).isNull();
    });
    assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();
    assertClearedStudyState(guest, focusId);
    verify(reservation).cancel(false);

    // 삭제 전에 이미 실행 큐에 들어간 예약을 종료 시각 뒤에 호출한다.
    roomTestClock.set(running.endsAt().plusMillis(1));
    oldEnd.run();
    assertClearedStudyState(guest, focusId);
    assertThat(send("GET", FOCUS_SUMMARY_URL, null, guest).statusCode()).isEqualTo(401);
  }

  @Test
  void lateRetryAndAuthenticatedLookupDoNotRestoreDeletedFocusData() throws Exception {
    GuestSession guest = signUp("자료삭제경합");
    holdInitialFocusEnd(new LinkedBlockingQueue<>());
    startFocus(guest);
    Instant settledAt = NOW.plusSeconds(45);
    roomTestClock.set(settledAt);
    focusSettlementService.settle(guest.guestId(), settledAt);
    DailyFocusId focusId = new DailyFocusId(guest.guestId(), SEOUL_TODAY);
    assertFocusTotals(guest, 45_000L);

    Thread testThread = Thread.currentThread();
    doAnswer(invocation -> Thread.currentThread() == testThread ? invocation.callRealMethod() : null)
        .when(focusSettlementScheduler).retryPendingFocus();
    visitStore.recordRetryableFailure(focusId, settledAt.minusSeconds(60), OptionalLong.of(45_000L));

    CountDownLatch lookupAuthenticated = new CountDownLatch(1);
    CountDownLatch allowLookup = new CountDownLatch(1);
    doAnswer(invocation -> {
      // 인증 필터를 통과한 HTTP 조회를 실제 누적 조회 직전에 멈춘다.
      lookupAuthenticated.countDown();
      assertThat(allowLookup.await(5, SECONDS)).isTrue();
      return invocation.callRealMethod();
    }).when(focusSummaryService).getSummary(guest.guestId());

    TransactionTemplate deleteTransaction = new TransactionTemplate(transactionManager);
    deleteTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    doAnswer(invocation -> {
      // 기존 재시도가 스냅샷을 확보한 뒤 별도 트랜잭션에서 삭제를 커밋한다.
      deleteTransaction.executeWithoutResult(status -> deleteGuestInH2(guest.guestId()));
      throw new TransientDataAccessResourceException("삭제 커밋 뒤 도착한 저장 실패");
    }).when(chunkWriter).saveChunk(argThat(chunk -> chunk.stream().anyMatch(s -> s.id().equals(focusId))));

    var lookup = http.sendAsync(request("GET", FOCUS_SUMMARY_URL, null, guest),
        HttpResponse.BodyHandlers.ofString());
    try {
      assertThat(lookupAuthenticated.await(5, SECONDS)).isTrue();
      focusSettlementScheduler.retryPendingFocus();
      verify(chunkWriter).saveChunk(argThat(chunk -> chunk.stream().anyMatch(s -> s.id().equals(focusId))));
      assertClearedStudyState(guest, focusId);
    } finally {
      allowLookup.countDown();
    }

    HttpResponse<String> response = lookup.get(5, SECONDS);
    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(objectMapper.readTree(response.body()).path("message").asString())
        .isEqualTo(ErrorCode.UNAUTHORIZED.getMessage());
    assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
    assertClearedStudyState(guest, focusId);
  }

  private void deleteGuestInH2(long guestId) {
    // H2가 생성한 FK에는 CASCADE가 없으므로 테스트용 설정 행을 같은 트랜잭션에서 먼저 지운다.
    jdbcTemplate.update("delete from guest_setting where guest_id = ?", guestId);
    assertThat(guestDeletionService.deleteGuest(guestId)).isTrue();
  }

  private void assertClearedStudyState(GuestSession guest, DailyFocusId focusId) {
    assertThat(timerStore.find(guest.guestId())).isEmpty();
    assertThat(visitStore.findVisitByGuestId(guest.guestId())).isZero();
    assertThat(focusSummaryService.getVisitFocusSnapshot(guest.guestId()).visitStartedAt()).isNull();
    assertThat(visitStore.pendingWritesGuestIds()).doesNotContain(focusId);
    assertThat(visitStore.findAllRetryIds()).doesNotContain(focusId);
    assertThatThrownBy(() -> visitStore.findDailyFocusByKey(focusId))
        .isInstanceOfSatisfying(ErrorException.class,
            exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.UNAUTHORIZED));
  }

  @Test
  void publishesLastDisconnectOnceWithGuestAndTimeDespiteDuplicateAndLateEvents() throws Exception {
    var activeSessions = meterRegistry.get("stomp.sessions.active").gauge();
    await("이전 STOMP 연결 정리").atMost(5, SECONDS)
        .untilAsserted(() -> assertThat(activeSessions.value()).isZero());
    GuestSession guest = signUp("마지막탭확인");
    StompSession firstTab = openSession(guest);
    StompSession secondTab = openSession(guest);
    awaitConnectedTabs(guest, 2);
    await("같은 게스트의 두 탭 집계").atMost(5, SECONDS)
        .untilAsserted(() -> assertThat(activeSessions.value()).isEqualTo(2.0));

    BlockingQueue<SessionDisconnectEvent> handledDisconnects = observeHandledDisconnects(guest);
    BlockingQueue<LastGuestSessionDisconnected> lastDisconnects = new LinkedBlockingQueue<>();
    ApplicationListener<ApplicationEvent> listener = observeLastDisconnects(guest, lastDisconnects);
    try {
      firstTab.disconnect();
      SessionDisconnectEvent firstClosed = handledDisconnects.poll(5, SECONDS);
      assertThat(firstClosed).as("첫 탭 종료 처리").isNotNull();
      awaitConnectedTabs(guest, 1);
      assertThat(activeSessions.value()).as("첫 탭 종료 후 연결 수").isEqualTo(1.0);
      awaitSubscriptionProbe(secondTab);
      assertThat(lastDisconnects).as("유효한 다른 탭이 남아 있는 경우").isEmpty();

      // 닫힌 첫 탭의 실제 세션 속성으로 지연된 CONNECTED 이벤트를 재현한다.
      SimpMessageHeaderAccessor connected = SimpMessageHeaderAccessor.create(SimpMessageType.CONNECT_ACK);
      connected.setSessionId(firstClosed.getSessionId());
      SimpAttributesContextHolder.setAttributesFromMessage(firstClosed.getMessage());
      try {
        sessionRegistry.onConnected(new SessionConnectedEvent(this,
            MessageBuilder.createMessage(new byte[0], connected.getMessageHeaders()),
            firstClosed.getUser()));
      } finally {
        SimpAttributesContextHolder.resetAttributes();
      }

      // 연결 시각과 마지막 탭 종료 시각을 구분해 이벤트에 기록된 시간을 확인한다.
      Instant lastClosedAt = NOW.plusSeconds(10);
      roomTestClock.set(lastClosedAt);
      secondTab.disconnect();
      SessionDisconnectEvent lastClosed = handledDisconnects.poll(5, SECONDS);
      assertThat(lastClosed).as("마지막 탭 종료 처리").isNotNull();
      assertThat(activeSessions.value()).as("마지막 탭 종료 후 연결 수").isZero();
      assertThat(lastClosed.getSessionId()).isNotEqualTo(firstClosed.getSessionId());
      LastGuestSessionDisconnected expected = new LastGuestSessionDisconnected(guest.guestId(),
          lastClosedAt);
      assertThat(lastDisconnects).containsExactly(expected);

      sessionRegistry.onDisconnected(lastClosed);
      assertThat(lastDisconnects).as("같은 종료 이벤트 재처리").containsExactly(expected);
    } finally {
      applicationContext.removeApplicationListener(listener);
    }
  }

  @ParameterizedTest(name = "무응답 처리 후 늦은 하트비트 전송 = {0}")
  @ValueSource(booleans = {true, false})
  void expiresAtSixtySecondsFromLastHeartbeatAndRejectsLateHeartbeat(boolean sendLateHeartbeat) throws Exception {
    GuestSession guest = signUp(sendLateHeartbeat ? "늦은하트비트" : "무응답후종료");
    BlockingQueue<LastGuestSessionDisconnected> lastDisconnects = new LinkedBlockingQueue<>();
    ApplicationListener<ApplicationEvent> listener = observeLastDisconnects(guest, lastDisconnects);
    BlockingQueue<HeartbeatDelivery> heartbeatDeliveries = new LinkedBlockingQueue<>();
    ChannelInterceptor probe = observeHeartbeats(guest, heartbeatDeliveries);
    BlockingQueue<SessionDisconnectEvent> socketClosures = observeHandledDisconnects(guest);
    holdInitialFocusEnd(new LinkedBlockingQueue<>());

    try (WebSocketSession tab = openHeartbeatTab(guest)) {
      TimerState running = startFocus(guest);
      Instant lastSignalAt = NOW.plusSeconds(5);
      roomTestClock.set(lastSignalAt);
      tab.sendMessage(new TextMessage("\n"));
      assertThat(heartbeatDeliveries.poll(5, SECONDS)).isEqualTo(new HeartbeatDelivery(true, null));

      roomTestClock.set(lastSignalAt.plusSeconds(59));
      sessionRegistry.expireInactiveSessions();
      assertThat(lastDisconnects).as("마지막 신호 후 59초").isEmpty();
      assertThat(timerStore.find(guest.guestId())).contains(running);

      Instant deadline = lastSignalAt.plusSeconds(60);
      LastGuestSessionDisconnected expected = new LastGuestSessionDisconnected(guest.guestId(), deadline);
      roomTestClock.set(deadline);
      sessionRegistry.expireInactiveSessions();
      await("마지막 신호 후 정확히 60초에 단절").atMost(5, SECONDS).untilAsserted(() -> {
        assertThat(lastDisconnects).containsExactly(expected);
        assertThat(timerStore.find(guest.guestId())).hasValueSatisfying(paused -> {
          assertThat(paused.status()).isEqualTo(TimerState.Status.PAUSED);
          assertThat(paused.pausedRemainingMs()).isEqualTo(Duration.between(deadline, running.endsAt()).toMillis());
        });
      });

      roomTestClock.set(deadline.plusSeconds(1));
      // STOMP 핸들러가 하트비트 거부 후 소켓을 닫으므로 클라이언트가 직접 닫는 경우를 따로 검증한다.
      if (sendLateHeartbeat) {
        tab.sendMessage(new TextMessage("\n"));
        HeartbeatDelivery late = heartbeatDeliveries.poll(5, SECONDS);
        assertThat(late).as("만료된 소켓의 늦은 하트비트").isNotNull();
        assertThat(late.sent()).isFalse();
        assertThat(late.failure()).isInstanceOf(AccessDeniedException.class)
            .hasMessage("만료된 STOMP 연결입니다. 다시 연결해 주세요.");
      } else {
        tab.close();
        assertThat(socketClosures.poll(5, SECONDS)).as("오래된 소켓의 종료 처리").isNotNull();
      }
      sessionRegistry.expireInactiveSessions();
      assertThat(lastDisconnects).containsExactly(expected);
      assertFocusTotals(guest, Duration.between(NOW, deadline).toMillis());
    } finally {
      inboundChannel.removeInterceptor(probe);
      applicationContext.removeApplicationListener(listener);
    }
  }

  @Test
  void keepsTimerRunningWhenAnotherTabContinuesSendingHeartbeats() throws Exception {
    GuestSession guest = signUp("하트비트유지");
    openSession(guest);
    BlockingQueue<LastGuestSessionDisconnected> lastDisconnects = new LinkedBlockingQueue<>();
    ApplicationListener<ApplicationEvent> listener = observeLastDisconnects(guest, lastDisconnects);
    BlockingQueue<HeartbeatDelivery> heartbeatDeliveries = new LinkedBlockingQueue<>();
    ChannelInterceptor probe = observeHeartbeats(guest, heartbeatDeliveries);
    ScheduledFuture<?> reservation = holdInitialFocusEnd(new LinkedBlockingQueue<>());

    try (WebSocketSession activeTab = openHeartbeatTab(guest)) {
      awaitConnectedTabs(guest, 2);
      TimerState running = startFocus(guest);

      // 아무 신호를 보내지 않는 탭이 만료된 이후에도 다른 탭은 20초마다 하트비트를 보낸다.
      for (long elapsedSeconds : List.of(20L, 40L, 60L, 80L)) {
        roomTestClock.set(NOW.plusSeconds(elapsedSeconds));
        activeTab.sendMessage(new TextMessage("\n"));
        assertThat(heartbeatDeliveries.poll(5, SECONDS))
            .isEqualTo(new HeartbeatDelivery(true, null));
        sessionRegistry.expireInactiveSessions();
        assertThat(lastDisconnects).isEmpty();
        assertThat(timerStore.find(guest.guestId())).contains(running);
      }
      verify(reservation, never()).cancel(false);
    } finally {
      inboundChannel.removeInterceptor(probe);
      applicationContext.removeApplicationListener(listener);
    }
  }

  @Test
  void restoresSeatAndVisitAtFiftyNineSecondsAndIgnoresDelayedExpiry() throws Exception {
    GuestSession guest = signUp("유예좌석복구");
    RoomConnection originalTab = joinRoom(guest);
    assertRoomMetrics(1, 1);
    RoomParticipant originalSeat = roomManager.findParticipation(guest.guestId()).orElseThrow();
    assertRoomVisit(guest, originalSeat, NOW, 0L);
    holdInitialFocusEnd(new LinkedBlockingQueue<>());
    startFocus(guest);

    Instant disconnectedAt = NOW.plusSeconds(45);
    BlockingQueue<SessionDisconnectEvent> closures = observeHandledDisconnects(guest);
    roomTestClock.set(disconnectedAt);
    originalTab.session.disconnect();
    assertThat(closures.poll(5, SECONDS)).as("기존 탭 종료 처리").isNotNull();
    assertRoomMetrics(1, 1);

    // 유예 중인 배정의 만료 검사가 이전 마감을 넘겨 늦게 실행되는 순서를 재현한다.
    Runnable delayedExpiry = () -> recoveryService.expireGraceIfDue(guest.guestId());
    roomTestClock.set(disconnectedAt.plusSeconds(59));
    StompSession recoveredTab = openSession(guest);
    awaitSubscriptionProbe(recoveredTab);
    assertRoomVisit(guest, originalSeat, NOW, 45_000L);
    assertFocusTotals(guest, 45_000L);

    roomTestClock.set(disconnectedAt.plusSeconds(61));
    delayedExpiry.run();
    assertThat(roomManager.findParticipation(guest.guestId())).contains(originalSeat);
    assertRoomMetrics(1, 1);
    assertRoomVisit(guest, originalSeat, NOW, 45_000L);
    assertFocusTotals(guest, 45_000L);
  }

  @Test
  void releasesSeatAtSixtySecondsDespiteRejectedReconnect() throws Exception {
    GuestSession guest = signUp("유예경계좌석");
    RoomConnection originalTab = joinRoom(guest);
    RoomParticipant originalSeat = roomManager.findParticipation(guest.guestId()).orElseThrow();
    holdInitialFocusEnd(new LinkedBlockingQueue<>());
    startFocus(guest);

    Instant disconnectedAt = NOW.plusSeconds(45);
    BlockingQueue<SessionDisconnectEvent> closures = observeHandledDisconnects(guest);
    roomTestClock.set(disconnectedAt);
    originalTab.session.disconnect();
    assertThat(closures.poll(5, SECONDS)).as("유예 시작 처리").isNotNull();
    assertRoomVisit(guest, originalSeat, NOW, 45_000L);

    Instant deadline = disconnectedAt.plusSeconds(60);
    roomTestClock.set(deadline.minusSeconds(1));
    var rejected = http.newWebSocketBuilder().subprotocols("v12.stomp")
        .header(HttpHeaders.COOKIE, "guestId=invalid-session-token")
        .buildAsync(URI.create("ws://localhost:" + port + "/ws-stomp"), new WebSocket.Listener() {})
        .thenAccept(WebSocket::abort);
    assertThatThrownBy(() -> rejected.get(5, SECONDS))
        .isInstanceOf(ExecutionException.class)
        .hasCauseInstanceOf(WebSocketHandshakeException.class)
        .satisfies(error -> assertThat(
            ((WebSocketHandshakeException) error.getCause()).getResponse().statusCode())
            .isEqualTo(401));
    assertRoomMetrics(1, 1);
    assertRoomVisit(guest, originalSeat, NOW, 45_000L);

    roomTestClock.set(deadline);
    RoomConnection reconnectedTab = connect(guest);
    assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, guest));
    assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();
    assertThat(roomManager.findParticipantsByRoomId(originalSeat.roomId())).isEmpty();
    assertRoomMetrics(0, 0);
    JsonNode summary = getData(FOCUS_SUMMARY_URL, guest);
    assertThat(summary.path("todayFocusMs").asLong()).isEqualTo(45_000L);
    assertThat(summary.path("visitFocusMs").asLong()).isZero();

    // 다시 공동 모드를 요청할 때만 새 배정이 생기며 공개 상태에도 새 방문 시각이 보인다.
    reconnectedTab.requestJoin();
    assertThat(reconnectedTab.nextResult().path("code").asInt()).isEqualTo(200);
    RoomParticipant newSeat = roomManager.findParticipation(guest.guestId()).orElseThrow();
    assertThat(newSeat.participationId()).isNotEqualTo(originalSeat.participationId());
    assertRoomMetrics(1, 1);
    assertRoomVisit(guest, newSeat, deadline, 0L);
  }

  @Test
  void restoresPausedTimerBeforeTwentyFourHoursAndLetsGuestResumeManually() throws Exception {
    GuestSession guest = signUp("타이머보관직전");
    DisconnectedTimer disconnected = disconnectRunningTimer(guest);
    TimerState paused = disconnected.paused();

    roomTestClock.set(disconnected.disconnectedAt().plusSeconds(60));
    assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, guest));
    assertThat(timerStore.find(guest.guestId())).contains(paused);

    Instant recoveryDeadline = disconnected.disconnectedAt().plus(Duration.ofHours(24));
    roomTestClock.set(recoveryDeadline.minusSeconds(1));
    StompSession restored = openSession(guest);
    awaitSubscriptionProbe(restored);

    JsonNode timer = getData(TIMER_URL, guest);
    assertThat(timer.path("status").asString()).isEqualTo("PAUSED");
    assertThat(timer.path("intervalId").asString()).isEqualTo(paused.intervalId().toString());
    assertThat(timer.path("remainingMs").asLong()).isEqualTo(paused.pausedRemainingMs());

    // 복구 뒤 원래 마감이 지나도 일시정지가 유지되며, 구간은 수동 재개 시각부터 다시 진행된다.
    roomTestClock.set(recoveryDeadline);
    timerStore.expireRecoveries();
    assertThat(timerStore.find(guest.guestId())).contains(paused);
    Instant resumedEndsAt = recoveryDeadline.plusMillis(paused.pausedRemainingMs());
    ScheduledFuture<?> newReservation = mock(ScheduledFuture.class);
    doReturn(newReservation).when(timerTaskScheduler).schedule(any(Runnable.class), eq(resumedEndsAt));

    assertThat(send("POST", TIMER_URL + "/actions", """
        {"action":"RESUME","intervalId":"%s"}
        """.formatted(paused.intervalId()), guest).statusCode()).isEqualTo(200);
    JsonNode resumed = getData(TIMER_URL, guest);
    assertThat(resumed.path("status").asString()).isEqualTo("RUNNING");
    assertThat(resumed.path("intervalId").asString()).isEqualTo(paused.intervalId().toString());
    assertThat(resumed.path("endsAt").asString()).isEqualTo(resumedEndsAt.toString());
    verify(timerTaskScheduler).schedule(any(Runnable.class), eq(resumedEndsAt));
  }

  @ParameterizedTest(name = "타이머 보관 마감 후 경과(초) = {0}")
  @ValueSource(longs = {0, 1})
  void resetsTimerAtOrAfterTwentyFourHoursAndRejectsStaleResume(long secondsAfterDeadline)
      throws Exception {
    GuestSession guest = signUp("타이머보관경계" + secondsAfterDeadline);
    DisconnectedTimer disconnected = disconnectRunningTimer(guest);

    Instant recoveryDeadline = disconnected.disconnectedAt().plus(Duration.ofHours(24));
    roomTestClock.set(recoveryDeadline.plusSeconds(secondsAfterDeadline));
    openSession(guest);
    assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, guest));

    JsonNode timer = getData(TIMER_URL, guest);
    assertThat(timer.path("status").asString()).isEqualTo("READY");
    assertThat(timer.path("phase").asString()).isEqualTo("FOCUS");
    assertThat(timer.path("durationMs").asLong()).isEqualTo(Duration.ofMinutes(25).toMillis());
    assertThat(timer.path("intervalId").isNull()).isTrue();
    assertThat(timer.path("remainingMs").isNull()).isTrue();

    HttpResponse<String> staleResume = send("POST", TIMER_URL + "/actions", """
        {"action":"RESUME","intervalId":"%s"}
        """.formatted(disconnected.paused().intervalId()), guest);
    assertThat(staleResume.statusCode()).isEqualTo(409);
    assertThat(objectMapper.readTree(staleResume.body()).path("message").asString())
        .isEqualTo(ErrorCode.TIMER_INTERVAL_MISMATCH.getMessage());
    assertThat(getData(TIMER_URL, guest)).isEqualTo(timer);
  }

  @Test
  void pausesAndSettlesFocusOnlyAfterLastTabClosesAndIgnoresOldReservation() throws Exception {
    GuestSession guest = signUp("단절집중정산");
    StompSession firstTab = openSession(guest);
    StompSession secondTab = openSession(guest);
    BlockingQueue<SessionDisconnectEvent> handledDisconnects = observeHandledDisconnects(guest);
    BlockingQueue<Runnable> endCallbacks = new LinkedBlockingQueue<>();
    ScheduledFuture<?> reservation = holdInitialFocusEnd(endCallbacks);
    TimerState running = startFocus(guest);
    Runnable oldEnd = endCallbacks.poll();
    assertThat(oldEnd).as("실제 종료 예약 콜백").isNotNull();

    roomTestClock.set(NOW.plusSeconds(15));
    firstTab.disconnect();
    assertThat(handledDisconnects.poll(5, SECONDS)).as("첫 탭 종료 처리").isNotNull();
    awaitSubscriptionProbe(secondTab);
    assertThat(timerStore.find(guest.guestId())).contains(running);
    verify(reservation, never()).cancel(false);

    roomTestClock.set(NOW.plusSeconds(45));
    secondTab.disconnect();
    assertThat(handledDisconnects.poll(5, SECONDS)).as("마지막 탭 종료 처리").isNotNull();

    TimerState paused = timerStore.find(guest.guestId()).orElseThrow();
    assertThat(paused.status()).isEqualTo(TimerState.Status.PAUSED);
    assertThat(paused.phase()).isEqualTo(TimerState.Phase.FOCUS);
    assertThat(paused.intervalId()).isEqualTo(running.intervalId());
    assertThat(paused.pausedRemainingMs()).isEqualTo(Duration.ofMinutes(25).minusSeconds(45).toMillis());
    assertFocusTotals(guest, 45_000L);
    verify(reservation).cancel(false);

    // 취소 시점에 이미 실행을 시작한 콜백처럼 예정 종료 시각 뒤에 기존 예약을 호출한다.
    roomTestClock.set(running.endsAt().plusSeconds(1));
    oldEnd.run();
    assertThat(timerStore.find(guest.guestId())).contains(paused);
    // 이 시각에는 기존 방문의 유예도 끝났다. 종료 예약이 오늘 누적을 다시 더하지 않아야 한다.
    JsonNode summary = getData(FOCUS_SUMMARY_URL, guest);
    assertThat(summary.path("todayFocusMs").asLong()).isEqualTo(45_000L);
    assertThat(summary.path("visitFocusMs").asLong()).isZero();
  }

  @Test
  void settlesAnOverdueFocusAndPausesTheAutoStartedBreakOnLastDisconnect() throws Exception {
    GuestSession guest = signUp("단절휴식전환");
    BlockingQueue<SessionDisconnectEvent> handledDisconnects = observeHandledDisconnects(guest);
    BlockingQueue<Runnable> endCallbacks = new LinkedBlockingQueue<>();
    ScheduledFuture<?> reservation = holdInitialFocusEnd(endCallbacks);
    assertThat(send("PATCH", TIMER_SETTINGS_URL, """
        {"autoTransition":true}
        """, guest).statusCode()).isEqualTo(200);
    TimerState running = startFocus(guest);
    assertThat(endCallbacks).hasSize(1);

    // 타이머 진행 시간을 건너뛰고, 무응답 마감 전에 실제 소켓 종료를 재현한다.
    roomTestClock.set(running.endsAt().minusSeconds(20));
    StompSession tab = openSession(guest);

    // 집중 종료 예약을 보류한 상태에서 단절 처리 자체가 자연 종료를 먼저 반영하는지 확인한다.
    roomTestClock.set(running.endsAt().plusSeconds(30));
    assertThat(timerStore.find(guest.guestId())).contains(running);
    tab.disconnect();
    assertThat(handledDisconnects.poll(5, SECONDS)).as("자동 전환 후 단절 처리").isNotNull();

    TimerState paused = timerStore.find(guest.guestId()).orElseThrow();
    assertThat(paused.phase()).isEqualTo(TimerState.Phase.SHORT_BREAK);
    assertThat(paused.status()).isEqualTo(TimerState.Status.PAUSED);
    assertThat(paused.intervalId()).isNotNull().isNotEqualTo(running.intervalId());
    assertThat(paused.completedFocusCount()).isEqualTo(1);
    assertThat(paused.pausedRemainingMs()).isEqualTo(Duration.ofMinutes(5).minusSeconds(30).toMillis());
    assertFocusTotals(guest, Duration.ofMinutes(25).toMillis());
    verify(reservation).cancel(false);
  }

  @Test
  void preservesAutoStartedBreakAndStartsSeatGraceAtHeartbeatTimeout() throws Exception {
    GuestSession guest = signUp("무응답휴식유예");
    BlockingQueue<Runnable> endCallbacks = new LinkedBlockingQueue<>();
    holdInitialFocusEnd(endCallbacks);
    assertThat(send("PATCH", TIMER_SETTINGS_URL, """
        {"autoTransition":true}
        """, guest).statusCode()).isEqualTo(200);
    TimerState running = startFocus(guest);
    Runnable endFocus = endCallbacks.poll();
    assertThat(endFocus).isNotNull();

    Instant lastSignalAt = running.endsAt().minusSeconds(30);
    Instant disconnectAt = lastSignalAt.plusSeconds(60);
    Instant graceDeadline = disconnectAt.plusSeconds(60);
    Instant breakEndsAt = running.endsAt().plus(Duration.ofMinutes(5));
    ScheduledFuture<?> breakReservation = mock(ScheduledFuture.class);
    doReturn(breakReservation).when(timerTaskScheduler).schedule(any(Runnable.class), eq(breakEndsAt));
    roomTestClock.set(lastSignalAt);

    try (WebSocketSession silentTab = openHeartbeatTab(guest)) {
      roomService.joinRoom(guest.guestId());
      RoomParticipant originalSeat = roomManager.findParticipation(guest.guestId()).orElseThrow();

      // 집중 종료 시점까지는 마지막 신호 후 60초가 지나지 않아 예정대로 휴식을 시작한다.
      roomTestClock.set(running.endsAt());
      endFocus.run();
      TimerState activeBreak = timerStore.find(guest.guestId()).orElseThrow();
      assertThat(activeBreak.phase()).isEqualTo(TimerState.Phase.SHORT_BREAK);
      assertThat(activeBreak.status()).isEqualTo(TimerState.Status.RUNNING);
      assertThat(activeBreak.endsAt()).isEqualTo(breakEndsAt);

      roomTestClock.set(disconnectAt);
      sessionRegistry.expireInactiveSessions();
      TimerState paused = timerStore.find(guest.guestId()).orElseThrow();
      assertThat(paused.phase()).isEqualTo(TimerState.Phase.SHORT_BREAK);
      assertThat(paused.status()).isEqualTo(TimerState.Status.PAUSED);
      assertThat(paused.intervalId()).isEqualTo(activeBreak.intervalId());
      assertThat(paused.pausedRemainingMs()).isEqualTo(Duration.ofMinutes(5).minusSeconds(30).toMillis());
      verify(breakReservation).cancel(false);

      // 무응답 마감으로부터 59초까지는 좌석·방문을 유지하고, 60초부터는 새 방문으로 시작한다.
      roomTestClock.set(graceDeadline.minusSeconds(1));
      assertRoomVisit(guest, originalSeat, NOW, Duration.ofMinutes(25).toMillis());
      roomTestClock.set(graceDeadline);
      awaitSubscriptionProbe(openSession(guest));
      assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, guest));
      JsonNode summary = getData(FOCUS_SUMMARY_URL, guest);
      assertThat(summary.path("todayFocusMs").asLong()).isEqualTo(Duration.ofMinutes(25).toMillis());
      assertThat(summary.path("visitFocusMs").asLong()).isZero();
      assertThat(timerStore.find(guest.guestId())).contains(paused);

      Instant resumedEndsAt = graceDeadline.plusMillis(paused.pausedRemainingMs());
      doReturn(mock(ScheduledFuture.class)).when(timerTaskScheduler)
          .schedule(any(Runnable.class), eq(resumedEndsAt));
      assertThat(send("POST", TIMER_URL + "/actions", """
          {"action":"RESUME","intervalId":"%s"}
          """.formatted(paused.intervalId()), guest).statusCode()).isEqualTo(200);
      JsonNode resumed = getData(TIMER_URL, guest);
      assertThat(resumed.path("status").asString()).isEqualTo("RUNNING");
      assertThat(resumed.path("intervalId").asString()).isEqualTo(paused.intervalId().toString());
      assertThat(resumed.path("endsAt").asString()).isEqualTo(resumedEndsAt.toString());
    }
  }

  @ParameterizedTest(name = "정기 무응답 검사 전에 실행되는 작업 = {0}")
  @EnumSource
  void pausesAtHeartbeatDeadlineBeforeDelayedScan(FirstAfterHeartbeatDeadline first) throws Exception {
    GuestSession guest = signUp("무응답경합" + first.ordinal());
    BlockingQueue<LastGuestSessionDisconnected> lastDisconnects = new LinkedBlockingQueue<>();
    ApplicationListener<ApplicationEvent> listener = observeLastDisconnects(guest, lastDisconnects);
    BlockingQueue<HeartbeatDelivery> heartbeatDeliveries = new LinkedBlockingQueue<>();
    ChannelInterceptor probe = observeHeartbeats(guest, heartbeatDeliveries);
    BlockingQueue<Runnable> endCallbacks = new LinkedBlockingQueue<>();
    ScheduledFuture<?> reservation = holdInitialFocusEnd(endCallbacks);
    Thread testThread = Thread.currentThread();
    // 이 테스트에서 호출한 정산만 실행해 조회·정산·종료 예약의 순서를 고정한다.
    doAnswer(invocation -> {
      if (Thread.currentThread() == testThread) {
        invocation.callRealMethod();
      }
      return null;
    }).when(focusSettlementScheduler).settleRunningFocus();

    try {
      assertThat(send("PATCH", TIMER_SETTINGS_URL, """
          {"autoTransition":true}
          """, guest).statusCode()).isEqualTo(200);
      TimerState running = startFocus(guest);
      Runnable endCallback = endCallbacks.poll();
      assertThat(endCallback).as("집중 종료 예약 콜백").isNotNull();
      Instant deadline = running.endsAt().minusMillis(500);
      Instant lastSignalAt = deadline.minusSeconds(60);
      long expectedFocusMs = Duration.between(running.runningSince(), deadline).toMillis();
      roomTestClock.set(lastSignalAt.minusSeconds(5));

      try (WebSocketSession tab = openHeartbeatTab(guest)) {
        roomService.joinRoom(guest.guestId());
        RoomParticipant seat = roomManager.findParticipation(guest.guestId()).orElseThrow();
        roomTestClock.set(lastSignalAt);
        tab.sendMessage(new TextMessage("\n"));
        assertThat(heartbeatDeliveries.poll(5, SECONDS)).isEqualTo(new HeartbeatDelivery(true, null));

        roomTestClock.set(running.endsAt());
        switch (first) {
          case END_TASK -> endCallback.run();
          case SETTLEMENT -> {
            focusSettlementScheduler.settleRunningFocus();
            assertThat(visitStore.findVisitByGuestId(guest.guestId())).isEqualTo(expectedFocusMs);
          }
          case FOCUS_SUMMARY -> assertFocusTotals(guest, expectedFocusMs);
          case ROOM_STATE -> {
            JsonNode state = getData(roomStateUrl(seat.roomId()), guest);
            JsonNode participant = findPublicParticipant(state, guest.guestId());
            assertThat(participant.path("visitFocusMs").asLong()).isEqualTo(expectedFocusMs);
            JsonNode timer = participant.path("timer");
            assertThat(timer.path("phase").asString()).isEqualTo("FOCUS");
            assertThat(timer.path("status").asString()).isEqualTo("PAUSED");
            assertThat(timer.path("remainingMs").asLong()).isEqualTo(500L);
          }
        }

        TimerState paused = timerStore.find(guest.guestId()).orElseThrow();
        assertThat(paused.status()).isEqualTo(TimerState.Status.PAUSED);
        assertThat(paused.phase()).isEqualTo(TimerState.Phase.FOCUS);
        assertThat(paused.intervalId()).isEqualTo(running.intervalId());
        assertThat(paused.pausedRemainingMs()).isEqualTo(500L);
        assertThat(paused.completedFocusCount()).isZero();
        verify(reservation).cancel(false);

        // 뒤늦게 실행되는 예약과 무응답 검사에서도 종료 이벤트나 집계가 중복되지 않는다.
        endCallback.run();
        sessionRegistry.expireInactiveSessions();
        assertThat(lastDisconnects).containsExactly(new LastGuestSessionDisconnected(guest.guestId(), deadline));
        assertThat(timerStore.find(guest.guestId())).contains(paused);
        assertFocusTotals(guest, expectedFocusMs);
      }
    } finally {
      inboundChannel.removeInterceptor(probe);
      applicationContext.removeApplicationListener(listener);
    }
  }

  @Test
  void createsFiftiethRoomWhenFortyNineRoomsAreFull() throws Exception {
    GuestSession existing = signUp("만석기존참여자");
    GuestSession newcomer = signUp("새방참여자");
    List<Room> fullRooms = seedOccupiedRooms(existing.guestId(), 49 * RoomSettings.DEFAULT_SEAT_COUNT);
    assertThat(fullRooms).hasSize(49).allSatisfy(room ->
        assertThat(roomManager.findParticipantsByRoomId(room.getRoomId())).hasSize(RoomSettings.DEFAULT_SEAT_COUNT));
    RoomConnection connection = connect(newcomer);

    connection.requestJoin();

    JsonNode response = connection.nextResult();
    assertThat(response.path("code").asInt()).isEqualTo(200);
    RoomParticipant assignment = roomManager.findParticipation(newcomer.guestId()).orElseThrow();
    assertThat(assignment.roomId()).isGreaterThan(fullRooms.getLast().getRoomId());
    assertThat(assignment.seatIndex()).isBetween(0, RoomSettings.DEFAULT_SEAT_COUNT - 1);
    JsonNode data = response.path("data");
    assertThat(data.path("roomId").asLong()).isEqualTo(assignment.roomId());
    assertAssignment(data.path("participants").path(Long.toString(newcomer.guestId())), assignment);
    assertThat(roomManager.findParticipantsByRoomId(assignment.roomId()))
        .containsOnlyKeys(newcomer.guestId()).containsEntry(newcomer.guestId(), assignment);
    verify(roomFactory, times(50)).createRoom();
  }

  @Test
  void assignsOneFullRoomAndOneOverflowSeatWithoutDuplicates() throws Exception {
    List<GuestSession> guests = signUpGuests("동시배정", RoomSettings.DEFAULT_SEAT_COUNT + 1);
    List<RoomConnection> connections = new ArrayList<>();
    for (GuestSession guest : guests) {
      connections.add(connect(guest));
    }
    Set<Long> guestIds = guests.stream().map(GuestSession::guestId).collect(Collectors.toSet());

    requestJoinsConcurrently(connections, guestIds::contains);

    List<RoomParticipant> assignments = new ArrayList<>();
    for (int index = 0; index < guests.size(); index++) {
      long guestId = guests.get(index).guestId();
      JsonNode result = connections.get(index).nextResult();
      assertThat(result.path("code").asInt()).isEqualTo(200);
      RoomParticipant assignment = roomManager.findParticipation(guestId).orElseThrow();
      JsonNode data = result.path("data");
      assertThat(data.path("roomId").asLong()).isEqualTo(assignment.roomId());
      assertAssignment(data.path("participants").path(Long.toString(guestId)), assignment);
      assignments.add(assignment);
    }

    var assignmentsByRoom = assignments.stream().collect(Collectors.groupingBy(RoomParticipant::roomId));
    assertThat(assignmentsByRoom.values()).extracting(List::size).containsExactlyInAnyOrder(RoomSettings.DEFAULT_SEAT_COUNT, 1);
    assertThat(assignmentsByRoom.values()).allSatisfy(roomAssignments ->
        assertThat(roomAssignments).extracting(RoomParticipant::seatIndex).doesNotHaveDuplicates());
    verify(roomFactory, times(2)).createRoom();
  }

  @Test
  void allowsOneConcurrentJoinAndKeepsExistingSeatAtCapacity() throws Exception {
    GuestSession existing = signUp("기존참여자");
    GuestSession first = signUp("신규참여자하나");
    GuestSession second = signUp("신규참여자둘");
    List<Room> rooms = seedOccupiedRooms(existing.guestId(), 50 * RoomSettings.DEFAULT_SEAT_COUNT - 1);
    RoomParticipant original = roomManager.findParticipation(existing.guestId()).orElseThrow();
    StudyState firstStudy = prepareStudyState(first);
    StudyState secondStudy = prepareStudyState(second);
    RoomConnection firstConnection = connect(first);
    RoomConnection secondConnection = connect(second);

    requestJoinsConcurrently(List.of(firstConnection, secondConnection),
        id -> id == first.guestId() || id == second.guestId());

    JsonNode firstResult = firstConnection.nextResult();
    JsonNode secondResult = secondConnection.nextResult();
    assertThat(List.of(firstResult.path("code").asInt(), secondResult.path("code").asInt()))
        .containsExactlyInAnyOrder(200, 409);

    boolean firstJoined = firstResult.path("code").asInt() == 200;
    GuestSession winner = firstJoined ? first : second;
    GuestSession rejected = firstJoined ? second : first;
    JsonNode success = firstJoined ? firstResult : secondResult;
    JsonNode conflict = firstJoined ? secondResult : firstResult;
    assertThat(success.path("data").path("roomId").asLong()).isEqualTo(rooms.getLast().getRoomId());
    assertThat(conflict.path("message").asString())
        .isEqualTo(ErrorCode.ROOM_CAPACITY_REACHED.getMessage());
    assertThat(roomManager.findParticipation(winner.guestId()).orElseThrow().seatIndex())
        .isEqualTo(17);
    assertThat(roomManager.findParticipation(rejected.guestId())).isEmpty();
    assertThat(readStudyState(rejected)).as("정원 초과로 거절된 게스트의 공부 상태")
        .isEqualTo(firstJoined ? secondStudy : firstStudy);
    assertThat(rooms).hasSize(50).allSatisfy(room ->
        assertThat(roomManager.findParticipantsByRoomId(room.getRoomId())).hasSize(RoomSettings.DEFAULT_SEAT_COUNT));

    RoomConnection existingConnection = connect(existing);
    existingConnection.requestJoin();
    JsonNode existingResult = existingConnection.nextResult();
    assertThat(existingResult.path("code").asInt()).isEqualTo(200);
    JsonNode existingSeat = existingResult.path("data").path("participants")
        .path(Long.toString(existing.guestId()));
    assertAssignment(existingSeat, original);
    assertThat(roomManager.findParticipation(existing.guestId())).contains(original);

    // 인원 상한에 여유가 생긴 뒤에도 방 개수 상한을 확인한다.
    roomManager.removeParticipation(existing.guestId());
    assertThatExceptionOfType(ErrorException.class).isThrownBy(roomManager::generateRoom)
        .satisfies(error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.ROOM_CAPACITY_REACHED));
    verify(roomFactory, times(50)).createRoom();
  }

  @Test
  void deliversCheerNotesOnlyToTheIntendedGuestInTheSameCafe() throws Exception {
    GuestSession sender = signUp("CheerSender");
    GuestSession recipient = signUp("NoteReceiver");
    GuestSession secondRecipient = signUp("SecondGuest");
    GuestSession outsider = signUp("Outsider");
    RoomConnection senderTab = joinRoom(sender);
    RoomConnection recipientTab = joinRoom(recipient);
    joinRoom(secondRecipient);
    RoomParticipant senderSeat = roomManager.findParticipation(sender.guestId()).orElseThrow();
    RoomParticipant recipientSeat = roomManager.findParticipation(recipient.guestId()).orElseThrow();
    assertThat(recipientSeat.roomId()).isEqualTo(senderSeat.roomId());

    JsonFrames senderInbox = new JsonFrames();
    JsonFrames recipientInbox = new JsonFrames();
    senderTab.session.subscribe("/user/queue/cheer-notes", senderInbox);
    recipientTab.session.subscribe("/user/queue/cheer-notes", recipientInbox);
    awaitSubscriptionProbe(senderTab.session);
    awaitSubscriptionProbe(recipientTab.session);

    Room otherRoom = roomManager.generateRoom();
    UUID otherParticipation = UUID.randomUUID();
    roomManager.addParticipation(new RoomParticipant(otherParticipation, outsider.guestId(),
        otherRoom.getRoomId(), 0, NOW));
    StompSession outsiderTab = openSession(outsider);
    JsonFrames outsiderInbox = new JsonFrames();
    outsiderTab.subscribe("/user/queue/cheer-notes", outsiderInbox);
    awaitSubscriptionProbe(outsiderTab);

    String url = ROOM_MEMBERSHIP_URL + "/cheer-notes";
    String request = """
        {"participationId":"%s","recipientId":"%s","messageId":"cheer","paperId":"toast"}
        """.formatted(senderSeat.participationId(), recipientSeat.participationId());
    assertThat(send("POST", url, request, null).statusCode()).isEqualTo(401);
    assertThat(send("POST", url, request.replace("toast", "unknown"), sender).statusCode())
        .isEqualTo(400);
    assertThat(send("POST", url, request.replace(recipientSeat.participationId().toString(),
        otherParticipation.toString()), sender).statusCode()).isEqualTo(409);
    assertThat(send("POST", url, request.replace(recipientSeat.participationId().toString(),
        senderSeat.participationId().toString()), sender).statusCode()).isEqualTo(400);

    assertNoContent(send("POST", url, request, sender));
    JsonNode event = recipientInbox.next("Received cheer note");
    assertThat(event.path("type").asString()).isEqualTo("CAFE_CHEER_NOTE");
    JsonNode note = event.path("data");
    assertThat(note.path("sender").asString()).isEqualTo("CheerSender");
    assertThat(note.path("sentAt").asString()).isEqualTo(NOW.toString());
    assertThat(note.path("recipientId").asString()).isEqualTo(recipientSeat.participationId().toString());
    assertThat(note.path("messageId").asString()).isEqualTo("cheer");
    assertThat(note.path("paperId").asString()).isEqualTo("toast");

    assertThat(send("POST", url, request, sender).statusCode()).isEqualTo(429);
    RoomParticipant secondRecipientSeat = roomManager.findParticipation(secondRecipient.guestId()).orElseThrow();
    assertThat(secondRecipientSeat.roomId()).isEqualTo(senderSeat.roomId());
    String anotherNote = request.replace(recipientSeat.participationId().toString(),
        secondRecipientSeat.participationId().toString());
    roomTestClock.set(NOW.plusMillis(29_999));
    assertThat(send("POST", url, anotherNote, sender).statusCode()).isEqualTo(429);
    assertThat(recipientInbox.messages.poll(200, MILLISECONDS)).isNull();

    Instant nextAllowedAt = NOW.plusSeconds(30);
    roomTestClock.set(nextAllowedAt);
    assertNoContent(send("POST", url, request, sender));
    JsonNode followingNote = recipientInbox.next("Received cheer note after cooldown").path("data");
    assertThat(followingNote.path("sentAt").asString()).isEqualTo(nextAllowedAt.toString());
    assertThat(senderInbox.messages.poll(200, MILLISECONDS)).isNull();
    assertThat(outsiderInbox.messages.poll(200, MILLISECONDS)).isNull();
  }

  @Test
  void givesBothConcurrentTabsTheSameSeatAndParticipation() throws Exception {
    GuestSession guest = signUp("동시입장게스트");
    RoomConnection firstTab = connect(guest);
    RoomConnection secondTab = connect(guest);

    requestJoinsConcurrently(List.of(firstTab, secondTab), id -> id == guest.guestId());

    JsonNode firstResult = firstTab.nextResult();
    JsonNode secondResult = secondTab.nextResult();
    assertThat(firstResult.path("code").asInt()).isEqualTo(200);
    assertThat(secondResult).isEqualTo(firstResult);

    RoomParticipant saved = roomManager.findParticipation(guest.guestId()).orElseThrow();
    JsonNode data = firstResult.path("data");
    assertThat(data.path("roomId").asLong()).isEqualTo(saved.roomId());
    assertAssignment(data.path("participants").path(Long.toString(guest.guestId())), saved);
    assertThat(roomManager.findParticipantsByRoomId(saved.roomId()))
        .containsOnlyKeys(guest.guestId()).containsEntry(guest.guestId(), saved);
    verify(roomFactory, times(1)).createRoom();
  }

  @Test
  void recoversTheExistingSeatAfterIgnoringTheJoinResponse() throws Exception {
    GuestSession guest = signUp("입장응답유실");
    StompSession session = openSession(guest);
    CountDownLatch responseDiscarded = new CountDownLatch(1);
    session.subscribe(ASSIGNMENT_SUBSCRIPTION, new StompSessionHandlerAdapter() {
      @Override
      public Type getPayloadType(StompHeaders headers) {
        return byte[].class;
      }

      @Override
      public void handleFrame(StompHeaders headers, Object payload) {
        // 소켓은 유지하면서 클라이언트가 입장 응답의 배정 정보를 놓친 상황을 재현한다.
        responseDiscarded.countDown();
      }
    });
    session.send(JOIN_DESTINATION, new byte[0]);
    assertThat(responseDiscarded.await(5, SECONDS)).as("입장 응답 폐기").isTrue();
    RoomParticipant original = roomManager.findParticipation(guest.guestId()).orElseThrow();

    JsonNode recovered = getData(ROOM_MEMBERSHIP_URL, guest);
    assertThat(recovered.path("mode").asString()).isEqualTo("SHARED");
    assertAssignment(recovered.path("assignment"), original);
    assertThat(getData(ROOM_MEMBERSHIP_URL, guest)).isEqualTo(recovered);
    assertThat(session.isConnected()).isTrue();
    assertThat(roomManager.findParticipation(guest.guestId())).contains(original);
    assertThat(roomManager.findParticipantsByRoomId(original.roomId()))
        .containsOnlyKeys(guest.guestId()).containsEntry(guest.guestId(), original);
    verify(roomService, times(1)).joinRoom(guest.guestId());
    verify(roomFactory, times(1)).createRoom();
  }

  @Test
  void returnsInternalErrorAndRemovesNewRoomWhenSeatSaveFails() throws Exception {
    GuestSession guest = signUp("새방배정실패");
    StudyState studyBefore = prepareStudyState(guest);
    doThrow(new IllegalStateException("좌석 저장 전 오류"))
        .doCallRealMethod()
        .when(roomManager).addParticipation(any(RoomParticipant.class));
    RoomConnection tab = connect(guest);
    JsonFrames membership = tab.subscribeToMembership();

    tab.requestJoin();

    assertInternalError(tab.nextResult());
    assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();
    assertThat(roomManager.findAvailableRoom(ignored -> false)).isEmpty();
    assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, guest));
    assertThat(readStudyState(guest)).as("새 방 배정 실패 직후 공부 상태").isEqualTo(studyBefore);
    assertThat(membership.messages.poll(300, MILLISECONDS)).as("실패한 배정의 확정 통지").isNull();
    verify(roomFactory, times(1)).createRoom();

    tab.requestJoin();
    assertThat(tab.nextResult().path("code").asInt()).isEqualTo(200);
    assertThat(nextMembership(membership).path("mode").asString()).isEqualTo("SHARED");
    verify(roomFactory, times(2)).createRoom();
  }

  @Test
  void removesOnlyTheFailedSeatWhenSavingToAnExistingRoomFails() throws Exception {
    GuestSession existing = signUp("기존방참여자");
    GuestSession guest = signUp("기존방배정실패");
    joinRoom(existing);
    RoomParticipant original = roomManager.findParticipation(existing.guestId()).orElseThrow();
    StudyState studyBefore = prepareStudyState(guest);
    doAnswer(invocation -> {
      // 좌석이 메모리에 기록된 직후, 배정이 확정되기 전에 실패한 상황을 재현한다.
      invocation.callRealMethod();
      throw new IllegalStateException("좌석 저장 직후 오류");
    }).when(roomManager).addParticipation(any(RoomParticipant.class));
    RoomConnection tab = connect(guest);

    tab.requestJoin();

    assertInternalError(tab.nextResult());
    assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();
    assertThat(roomManager.findRoomByGuestId(existing.guestId()).map(Room::getRoomId))
        .contains(original.roomId());
    assertThat(roomManager.findParticipantsByRoomId(original.roomId()))
        .containsOnlyKeys(existing.guestId()).containsEntry(existing.guestId(), original);
    assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, guest));
    assertThat(readStudyState(guest)).as("기존 방 배정 실패 직후 공부 상태").isEqualTo(studyBefore);
    verify(roomFactory, times(1)).createRoom();
  }

  @Test
  void favorsConnectedGuestsAmongRoomsWithVacanciesAndAssignsOnlyFreeSeats() throws Exception {
    Room fullRoom = seedRoom(Set.of(),
        signUp("만석접속하나"), signUp("만석접속둘"), signUp("만석접속셋"));

    // 17석을 차지한 방에는 같은 게스트의 두 탭이 연결되어 있다.
    GuestSession guestWithTwoTabs = signUp("두탭참여자");
    Room moreOccupiedRoom = seedRoom(Set.of(RoomSettings.DEFAULT_SEAT_COUNT - 1), guestWithTwoTabs);
    connect(guestWithTwoTabs);
    awaitConnectedTabs(guestWithTwoTabs, 2);

    // 16석을 차지한 방에는 서로 다른 두 게스트가 연결되어 있다.
    Set<Integer> freeSeats = Set.of(4, 13);
    Room moreConnectedRoom = seedRoom(freeSeats, signUp("우선접속하나"), signUp("우선접속둘"));
    GuestSession firstGuest = signUp("빈자리요청하나");
    GuestSession secondGuest = signUp("빈자리요청둘");

    joinRoom(firstGuest);
    RoomParticipant firstSeat = roomManager.findParticipation(firstGuest.guestId()).orElseThrow();
    assertThat(firstSeat.roomId()).isEqualTo(moreConnectedRoom.getRoomId());
    assertThat(freeSeats).contains(firstSeat.seatIndex());

    joinRoom(secondGuest);
    RoomParticipant secondSeat = roomManager.findParticipation(secondGuest.guestId()).orElseThrow();
    assertThat(secondSeat.roomId()).isEqualTo(moreConnectedRoom.getRoomId());
    assertThat(List.of(firstSeat.seatIndex(), secondSeat.seatIndex()))
        .containsExactlyInAnyOrderElementsOf(freeSeats);
    assertThat(roomManager.findParticipation(firstGuest.guestId())).contains(firstSeat);
    assertThat(roomManager.findParticipantsByRoomId(fullRoom.getRoomId())).hasSize(RoomSettings.DEFAULT_SEAT_COUNT);
    assertThat(roomManager.findParticipantsByRoomId(moreOccupiedRoom.getRoomId())).hasSize(RoomSettings.DEFAULT_SEAT_COUNT - 1);
    assertThat(roomManager.findParticipantsByRoomId(moreConnectedRoom.getRoomId())).hasSize(RoomSettings.DEFAULT_SEAT_COUNT);
    verify(roomFactory, times(3)).createRoom();
  }

  @Test
  void selectsRoomWithVacanciesWhenSmallerRoomIsFull() throws Exception {
    doReturn(Room.create(41L, new RoomSettings(16)), Room.create(42L, new RoomSettings(RoomSettings.DEFAULT_SEAT_COUNT)))
        .when(roomFactory).createRoom();
    List<GuestSession> smallerRoomGuests = signUpGuests("소형방기존", 16);
    List<GuestSession> largerRoomGuests = signUpGuests("기본방기존", 15);
    Set<Integer> freeSeats = Set.of(15, 16, 17);
    Room smallerRoom = seedRoom(Set.of(), smallerRoomGuests.toArray(GuestSession[]::new));
    Room largerRoom = seedRoom(freeSeats, largerRoomGuests.toArray(GuestSession[]::new));
    GuestSession newcomer = signUp("다른정원입장");

    joinRoom(newcomer);

    RoomParticipant assignment = roomManager.findParticipation(newcomer.guestId()).orElseThrow();
    assertThat(assignment.roomId()).isEqualTo(largerRoom.getRoomId());
    assertThat(freeSeats).contains(assignment.seatIndex());
    assertThat(roomManager.findParticipantsByRoomId(smallerRoom.getRoomId())).hasSize(16);
    assertThat(roomManager.findParticipantsByRoomId(largerRoom.getRoomId()))
        .hasSize(16).containsEntry(newcomer.guestId(), assignment);
    verify(roomFactory, times(2)).createRoom();
  }

  @Test
  void favorsEarlierRoomWhenConnectedGuestCountsTie() throws Exception {
    // HashMap 순회에서 나중 방이 먼저 나올 수 있는 ID로 생성 순서 비교를 확인한다.
    RoomSettings settings = new RoomSettings(RoomSettings.DEFAULT_SEAT_COUNT);
    doReturn(Room.create(31L, settings), Room.create(32L, settings)).when(roomFactory).createRoom();
    Room olderRoom = seedRoom(Set.of(3, 14), signUp("이전방접속자"));
    Room newerRoom = seedRoom(Set.of(RoomSettings.DEFAULT_SEAT_COUNT - 1), signUp("최근방접속자"));
    GuestSession guest = signUp("동률방요청자");

    joinRoom(guest);

    RoomParticipant assignment = roomManager.findParticipation(guest.guestId()).orElseThrow();
    assertThat(assignment.roomId()).isEqualTo(olderRoom.getRoomId());
    assertThat(assignment.seatIndex()).isIn(3, 14);
    assertThat(roomManager.findParticipantsByRoomId(newerRoom.getRoomId())).hasSize(RoomSettings.DEFAULT_SEAT_COUNT - 1);
    verify(roomFactory, times(2)).createRoom();
  }

  @Test
  void queriesMembershipWithoutAllocatingASeat() throws Exception {
    GuestSession guest = signUp("배정조회게스트");

    JsonNode solo = getData(ROOM_MEMBERSHIP_URL, guest);
    assertSoloMembership(solo);
    assertThat(getData(ROOM_MEMBERSHIP_URL, guest)).isEqualTo(solo);
    assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();
    verify(roomFactory, never()).createRoom();

    joinRoom(guest);
    RoomParticipant original = roomManager.findParticipation(guest.guestId()).orElseThrow();
    JsonNode shared = getData(ROOM_MEMBERSHIP_URL, guest);
    assertThat(shared.path("mode").asString()).isEqualTo("SHARED");
    assertAssignment(shared.path("assignment"), original);
    assertThat(getData(ROOM_MEMBERSHIP_URL, guest)).isEqualTo(shared);
    assertThat(roomManager.findParticipation(guest.guestId())).contains(original);
    verify(roomFactory, times(1)).createRoom();
  }

  @Test
  void requiresCookieAndUsesAuthenticatedGuestForMembershipLookup() throws Exception {
    GuestSession guest = signUp("배정조회본인");
    GuestSession other = signUp("배정조회타인");
    joinRoom(guest);
    joinRoom(other);
    RoomParticipant ownAssignment = roomManager.findParticipation(guest.guestId()).orElseThrow();
    RoomParticipant otherAssignment = roomManager.findParticipation(other.guestId()).orElseThrow();
    assertThat(ownAssignment.participationId()).isNotEqualTo(otherAssignment.participationId());
    String query = ROOM_MEMBERSHIP_URL + "?guestId=" + other.guestId();

    HttpResponse<String> unauthenticated = send("GET", query, null, null);
    assertThat(unauthenticated.statusCode()).isEqualTo(401);
    JsonNode error = objectMapper.readTree(unauthenticated.body());
    assertThat(error.path("message").asString()).isEqualTo(ErrorCode.UNAUTHORIZED.getMessage());
    assertThat(error.path("data").isNull()).isTrue();

    JsonNode membership = getData(query, guest);
    assertThat(membership.path("mode").asString()).isEqualTo("SHARED");
    assertAssignment(membership.path("assignment"), ownAssignment);
  }

  @Test
  void returnsSeatProfileTimerAndVisitFocusForSameRoomMembers() throws Exception {
    GuestSession viewer = signUp("방상태조회자");
    GuestSession member = signUp("방상태집중자");
    joinRoom(viewer);
    joinRoom(member);
    RoomParticipant seat = roomManager.findParticipation(member.guestId()).orElseThrow();
    TimerState running = prepareRunningFocus(member.guestId(), NOW.minusSeconds(15));
    assertThat(visitStore.findVisitByGuestId(member.guestId())).isEqualTo(30_000L);

    JsonNode state = getData(roomStateUrl(seat.roomId()), viewer);

    assertThat(state.path("roomId").asLong()).isEqualTo(seat.roomId());
    assertThat(state.path("participants").size()).isEqualTo(2);
    JsonNode participant = findPublicParticipant(state, member.guestId());
    assertThat(participant.path("seatIndex").asInt()).isEqualTo(seat.seatIndex());
    assertThat(participant.path("participationId").asString())
        .isEqualTo(seat.participationId().toString());
    JsonNode profile = participant.path("profile");
    assertThat(profile.path("nickname").asString()).isEqualTo("방상태집중자");
    assertThat(profile.path("characterType").asString()).isEqualTo("Default_Male");
    assertThat(profile.path("drinkType").asString()).isEqualTo("Americano_ICE");
    JsonNode timer = participant.path("timer");
    assertThat(timer.path("phase").asString()).isEqualTo("FOCUS");
    assertThat(timer.path("status").asString()).isEqualTo("RUNNING");
    assertThat(timer.path("durationMs").asLong()).isEqualTo(running.durationMs());
    assertThat(timer.path("endsAt").asString()).isEqualTo(running.endsAt().toString());
    assertThat(timer.path("serverNow").asString()).isEqualTo(NOW.toString());
    // 정산된 30초와 실행 중인 미정산 15초가 방문 누적에 합쳐진다.
    assertThat(participant.path("visitFocusMs").asLong()).isEqualTo(45_000L);
    assertThat(visitStore.findVisitByGuestId(member.guestId())).isEqualTo(30_000L);
    assertThat(findPublicParticipant(state, viewer.guestId()).path("timer").path("status").asString())
        .isEqualTo("READY");
  }

  @Test
  void advancesRoomRevisionsIndependently() throws Exception {
    GuestSession first = signUp("순번첫방");
    GuestSession second = signUp("순번둘째방");
    GuestSession visitor = signUp("순번방문자");
    // 첫 번째 방의 마지막 좌석을 채워 두 번째 게스트가 새 방에 배정되게 한다.
    seedRoom(Set.of(0));
    joinRoom(first);
    joinRoom(second);
    RoomParticipant firstSeat = roomManager.findParticipation(first.guestId()).orElseThrow();
    long firstRoomId = firstSeat.roomId();
    long secondRoomId = roomManager.findParticipation(second.guestId()).orElseThrow().roomId();
    assertThat(firstRoomId).isNotEqualTo(secondRoomId);
    JsonFrames firstEvents = subscribeToRoom(openSession(first), firstRoomId);
    JsonFrames secondEvents = subscribeToRoom(openSession(second), secondRoomId);
    assertThat(getData(roomStateUrl(firstRoomId), first).path("revision").asLong()).isEqualTo(1);
    assertThat(getData(roomStateUrl(secondRoomId), second).path("revision").asLong()).isEqualTo(1);

    joinRoom(visitor);
    JsonNode joined = secondEvents.next("두 번째 방 입장 통지");
    assertThat(joined.path("type").asString()).isEqualTo("ROOM_MEMBER_JOINED");
    assertThat(joined.path("revision").asLong()).isEqualTo(2);
    assertThat(getData(roomStateUrl(firstRoomId), first).path("revision").asLong()).isEqualTo(1);

    assertThat(send("PATCH", PROFILE_URL, """
        {"nickname":"순번첫방수정"}
        """, first).statusCode()).isEqualTo(200);
    JsonNode updated = firstEvents.next("첫 번째 방 프로필 통지");
    roomMemberUpdateData(updated, firstSeat);
    assertThat(updated.path("revision").asLong()).isEqualTo(2);
    assertThat(getData(roomStateUrl(secondRoomId), second).path("revision").asLong()).isEqualTo(2);

    assertNoContent(send("DELETE", ROOM_MEMBERSHIP_URL, null, visitor));
    JsonNode left = secondEvents.next("두 번째 방 퇴장 통지");
    assertThat(left.path("type").asString()).isEqualTo("ROOM_MEMBER_LEFT");
    assertThat(left.path("revision").asLong()).isEqualTo(3);
    assertThat(getData(roomStateUrl(secondRoomId), second).path("revision").asLong()).isEqualTo(3);
    assertThat(getData(roomStateUrl(firstRoomId), first).path("revision").asLong()).isEqualTo(2);
  }

  @Test
  void returnsRevisionForRosterCopiedBeforeConcurrentJoin() throws Exception {
    GuestSession viewer = signUp("순번조회자");
    GuestSession visitor = signUp("겹친입장자");
    joinRoom(viewer);
    long roomId = roomManager.findParticipation(viewer.guestId()).orElseThrow().roomId();
    JsonFrames events = subscribeToRoom(openSession(viewer), roomId);

    // GET이 참여자 목록을 복사한 뒤 응답을 완성하기 전에 입장 통지가 오도록 제어한다.
    CountDownLatch rosterCopied = new CountDownLatch(1);
    CountDownLatch resumeStateRead = new CountDownLatch(1);
    doAnswer(invocation -> {
      rosterCopied.countDown();
      assertThat(resumeStateRead.await(10, SECONDS)).as("방 상태 조회 재개").isTrue();
      return invocation.callRealMethod();
    }).when(focusSummaryService).getVisitFocusSnapshot(viewer.guestId());

    CompletableFuture<HttpResponse<String>> stateResponse = http.sendAsync(
        request("GET", roomStateUrl(roomId), null, viewer), HttpResponse.BodyHandlers.ofString());
    JsonNode joined;
    try {
      assertThat(rosterCopied.await(5, SECONDS)).as("GET 참여자 목록 복사 완료").isTrue();
      joinRoom(visitor);
      joined = events.next("GET 응답 전에 받은 입장 통지");
      assertThat(stateResponse.isDone()).isFalse();
    } finally {
      resumeStateRead.countDown();
    }

    HttpResponse<String> response = stateResponse.get(5, SECONDS);
    assertThat(response.statusCode()).isEqualTo(200);
    JsonNode state = objectMapper.readTree(response.body()).path("data");
    long stateRevision = state.path("revision").asLong();
    assertThat(stateRevision).isEqualTo(1);
    assertThat(state.path("participants").size()).isEqualTo(1);
    JsonNode viewerSeat = findPublicParticipant(state, viewer.guestId());

    assertThat(joined.path("type").asString()).isEqualTo("ROOM_MEMBER_JOINED");
    assertThat(joined.path("roomId").asLong()).isEqualTo(roomId);
    assertThat(joined.path("revision").asLong()).isEqualTo(stateRevision + 1);
    JsonNode joinedSeat = joined.path("data");
    assertThat(joinedSeat.path("guestId").asLong()).isEqualTo(visitor.guestId());

    // 이전 목록에 통지의 좌석을 반영하면 다시 조회한 방의 좌석 배정과 일치한다.
    JsonNode refreshed = getData(roomStateUrl(roomId), viewer);
    assertThat(refreshed.path("revision")).isEqualTo(joined.path("revision"));
    assertThat(refreshed.path("participants").size()).isEqualTo(2);
    assertThat(findPublicParticipant(refreshed, viewer.guestId())).isEqualTo(viewerSeat);
    JsonNode visitorSeat = findPublicParticipant(refreshed, visitor.guestId());
    assertThat(visitorSeat.path("participationId")).isEqualTo(joinedSeat.path("participationId"));
    assertThat(visitorSeat.path("seatIndex")).isEqualTo(joinedSeat.path("seatIndex"));
  }

  @Test
  void preservesVisitStartWhenJoiningRoomAfterFocusingSolo() throws Exception {
    GuestSession guest = signUp("개인방문시각");
    Instant visitStartedAt = NOW.minusSeconds(45);
    roomTestClock.set(visitStartedAt);
    assertThat(send("POST", "/api/v1/guests/me", null, guest).statusCode()).isEqualTo(200);
    assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, guest));

    focusIdsWithFixtures.add(new DailyFocusId(guest.guestId(), SEOUL_TODAY));
    assertThat(send("POST", TIMER_URL + "/actions", """
        {"action":"START"}
        """, guest).statusCode()).isEqualTo(200);
    TimerState running = timerStore.find(guest.guestId()).orElseThrow();

    // 개인 모드에서 집중한 뒤 방에 들어가므로 방문 시작과 방 입장 시각이 다르다.
    roomTestClock.set(NOW);
    assertThat(getData(FOCUS_SUMMARY_URL, guest).path("visitFocusMs").asLong()).isEqualTo(45_000L);
    GuestSession viewer = signUp("방문시각조회자");
    joinRoom(viewer);
    joinRoom(guest);
    RoomParticipant assignment = roomManager.findParticipation(guest.guestId()).orElseThrow();
    assertThat(assignment.joinedAt()).isEqualTo(NOW);

    JsonNode roomState = getData(roomStateUrl(assignment.roomId()), viewer);
    JsonNode participant = findPublicParticipant(roomState, guest.guestId());
    assertThat(participant.path("visitStartedAt").asString()).isEqualTo(visitStartedAt.toString());
    assertThat(participant.path("visitFocusMs").asLong()).isEqualTo(45_000L);

    assertThat(send("POST", TIMER_URL + "/actions", """
        {"action":"STOP","intervalId":"%s"}
        """.formatted(running.intervalId()), guest).statusCode()).isEqualTo(200);
  }

  @Test
  void requiresCookieAndCurrentRoomAssignmentForPublicState() throws Exception {
    GuestSession member = signUp("방상태본인");
    GuestSession other = signUp("방상태타인");
    GuestSession solo = signUp("방상태개인");
    joinRoom(member);
    long roomId = roomManager.findParticipation(member.guestId()).orElseThrow().roomId();
    Room otherRoom = roomManager.generateRoom();
    roomManager.addParticipation(new RoomParticipant(
        UUID.randomUUID(), other.guestId(), otherRoom.getRoomId(), 0, NOW));

    assertRoomStateError(roomId, null, ErrorCode.UNAUTHORIZED);
    assertRoomStateError(roomId, other, ErrorCode.ROOM_ACCESS_DENIED);
    assertRoomStateError(roomId, solo, ErrorCode.ROOM_ACCESS_DENIED);
  }

  @Test
  void exposesCurrentTaskTitleOnlyWhileSharedAndValid() throws Exception {
    GuestSession viewer = signUp("공개제목조회자");
    GuestSession owner = signUp("공개제목소유자");
    joinRoom(viewer);
    joinRoom(owner);
    long roomId = roomManager.findParticipation(owner.guestId()).orElseThrow().roomId();

    long todoId = createAndSelectTodo(owner);
    assertThat(getPublicTaskTitle(roomId, viewer, owner).asString()).isEqualTo("집중할 일");

    setTaskSharing(owner, false);
    assertThat(getPublicTaskTitle(roomId, viewer, owner).isNull()).as("공개 OFF").isTrue();
    setTaskSharing(owner, true);
    assertThat(getPublicTaskTitle(roomId, viewer, owner).asString()).isEqualTo("집중할 일");

    assertNoContent(send("DELETE", TODOS_URL + "/current", null, owner));
    assertThat(getPublicTaskTitle(roomId, viewer, owner).isNull()).as("선택 해제").isTrue();

    selectCurrentTodo(owner, todoId);
    assertThat(getPublicTaskTitle(roomId, viewer, owner).asString()).isEqualTo("집중할 일");
    assertThat(send("PUT", TODOS_URL + "/" + todoId + "/completion", null, owner).statusCode())
        .isEqualTo(200);
    assertThat(getPublicTaskTitle(roomId, viewer, owner).isNull()).as("완료").isTrue();

    long toDelete = createAndSelectTodo(owner);
    assertThat(getPublicTaskTitle(roomId, viewer, owner).asString()).isEqualTo("집중할 일");
    assertNoContent(send("DELETE", TODOS_URL + "/" + toDelete, null, owner));
    assertThat(getPublicTaskTitle(roomId, viewer, owner).isNull()).as("삭제").isTrue();
  }

  @Test
  void movesToSeatEighteenAndKeepsTheCurrentRoomSubscriptions() throws Exception {
    GuestSession owner = signUp("좌석변경당사자");
    GuestSession viewer = signUp("좌석변경관찰자");
    Room room = roomManager.generateRoom();
    long roomId = room.getRoomId();
    var seat = new RoomParticipant(UUID.randomUUID(), owner.guestId(), roomId, 0, NOW);
    roomManager.addParticipation(seat);
    roomManager.addParticipation(new RoomParticipant(UUID.randomUUID(), viewer.guestId(), roomId, 1, NOW));

    StompSession ownerTab = openSession(owner);
    JsonFrames ownerEvents = subscribeToRoom(ownerTab, roomId);
    JsonFrames membershipEvents = new JsonFrames();
    ownerTab.subscribe(MEMBERSHIP_SUBSCRIPTION, membershipEvents);
    awaitSubscriptionProbe(ownerTab);
    StompSession viewerTab = openSession(viewer);
    JsonFrames viewerEvents = subscribeToRoom(viewerTab, roomId);

    assertThat(send("PATCH", ROOM_SEAT_URL, seatSelection(seat, 18), null).statusCode()).isEqualTo(401);
    assertThat(send("PATCH", ROOM_SEAT_URL, seatSelection(seat, 19), owner).statusCode()).isEqualTo(400);
    assertThat(send("PATCH", ROOM_SEAT_URL, seatSelection(seat, 2.5), owner).statusCode()).isEqualTo(400);
    assertThat(send("PATCH", ROOM_SEAT_URL, seatSelection(seat, 2), owner).statusCode()).isEqualTo(409);
    assertThat(send("PATCH", ROOM_SEAT_URL, seatSelection(seat, 18), viewer).statusCode()).isEqualTo(409);
    assertThat(roomManager.findParticipation(owner.guestId())).contains(seat);

    HttpResponse<String> response = send("PATCH", ROOM_SEAT_URL, seatSelection(seat, 18), owner);
    assertThat(response.statusCode()).isEqualTo(200);
    JsonNode membership = objectMapper.readTree(response.body()).path("data");
    assertThat(membership.path("assignment").path("seatIndex").asInt()).isEqualTo(17);
    assertThat(membership).isEqualTo(nextMembership(membershipEvents));
    assertThat(membership).isEqualTo(getData(ROOM_MEMBERSHIP_URL, owner));
    RoomParticipant moved = roomManager.findParticipation(owner.guestId()).orElseThrow();
    assertThat(moved.sameParticipation(seat)).isTrue();
    assertThat(moved.joinedAt()).isEqualTo(seat.joinedAt());

    JsonNode update = viewerEvents.next("좌석 업데이트");
    assertThat(roomMemberUpdateData(update, seat).path("seatIndex").asInt()).isEqualTo(17);
    assertThat(ownerEvents.next("이동한 사용자에게 전달된 방 업데이트")).isEqualTo(update);
    JsonNode state = getData(roomStateUrl(roomId), viewer);
    assertThat(state.path("revision").asLong()).isEqualTo(update.path("revision").asLong());
    assertThat(findPublicParticipant(state, owner.guestId()).path("seatIndex").asInt()).isEqualTo(17);

    assertThat(send("PATCH", ROOM_SEAT_URL, seatSelection(seat, 18), owner).statusCode()).isEqualTo(200);
    awaitSubscriptionProbe(ownerTab);
    awaitSubscriptionProbe(viewerTab);
    assertThat(viewerEvents.messages).isEmpty();
    assertThat(membershipEvents.messages).isEmpty();

    var viewerSeat = roomManager.findParticipation(viewer.guestId()).orElseThrow();
    assertThat(send("PATCH", ROOM_SEAT_URL, seatSelection(viewerSeat, 1), viewer).statusCode())
        .isEqualTo(200);
    assertThat(roomManager.findParticipation(viewer.guestId()).orElseThrow().seatIndex()).isZero();
  }

  @Test
  void announcesRepeatCoffeeOrdersToTheRoomWithoutChangingItsRevision() throws Exception {
    GuestSession owner = signUp("CoffeeOwner");
    GuestSession viewer = signUp("CoffeeViewer");
    long roomId = roomManager.generateRoom().getRoomId();
    var seat = new RoomParticipant(UUID.randomUUID(), owner.guestId(), roomId, 0, NOW);
    roomManager.addParticipation(seat);
    roomManager.addParticipation(new RoomParticipant(UUID.randomUUID(), viewer.guestId(), roomId, 1, NOW));
    JsonFrames viewerEvents = subscribeToRoom(openSession(viewer), roomId);
    long revision = getData(roomStateUrl(roomId), viewer).path("revision").asLong();
    String order = ROOM_MEMBERSHIP_URL + "/coffee-orders?participationId=" + seat.participationId()
        + "&drinkType=Americano_ICE";

    assertThat(send("POST", order, null, null).statusCode()).isEqualTo(401);
    assertThat(send("POST", order, null, viewer).statusCode()).isEqualTo(409);
    for (int attempt = 0; attempt < 2; attempt++) {
      assertNoContent(send("POST", order, null, owner));
      JsonNode event = viewerEvents.next("coffee order");
      assertThat(event.path("type").asString()).isEqualTo("CAFE_COFFEE_ORDERED");
      assertThat(event.path("roomId").asLong()).isEqualTo(roomId);
      assertThat(event.path("data").path("participationId").asString()).isEqualTo(seat.participationId().toString());
      assertThat(event.path("data").path("nickname").asString()).isEqualTo("CoffeeOwner");
      assertThat(event.path("data").path("drinkType").asString()).isEqualTo("Americano_ICE");
    }
    assertThat(getData(roomStateUrl(roomId), viewer).path("revision").asLong()).isEqualTo(revision);
  }

  @Test
  void sharesTablePropsInRoomEventsAndSnapshots() throws Exception {
    GuestSession owner = signUp("PropOwner");
    GuestSession viewer = signUp("PropViewer");
    long roomId = roomManager.generateRoom().getRoomId();
    var seat = new RoomParticipant(UUID.randomUUID(), owner.guestId(), roomId, 0, NOW);
    var viewerSeat = new RoomParticipant(UUID.randomUUID(), viewer.guestId(), roomId, 1, NOW);
    roomManager.addParticipation(seat);
    roomManager.addParticipation(viewerSeat);
    JsonFrames viewerEvents = subscribeToRoom(openSession(viewer), roomId);
    String url = ROOM_MEMBERSHIP_URL + "/table-prop";
    String selection = objectMapper.writeValueAsString(Map.of("participationId", seat.participationId(),
        "expectedRevision", 0, "tableProp", "LAPTOP_WHITE"));

    assertThat(send("PATCH", url, selection, null).statusCode()).isEqualTo(401);
    assertThat(send("PATCH", url, selection, viewer).statusCode()).isEqualTo(409);
    assertNoContent(send("PATCH", url, selection, owner));
    JsonNode placed = viewerEvents.next("shared laptop");
    assertThat(roomMemberUpdateData(placed, seat).path("tableProp").asString())
        .isEqualTo("LAPTOP_WHITE");
    JsonNode snapshot = getData(roomStateUrl(roomId), viewer);
    assertThat(findPublicParticipant(snapshot, owner.guestId()).path("tableProp").asString())
        .isEqualTo("LAPTOP_WHITE");

    String staleSelection = objectMapper.writeValueAsString(Map.of(
        "participationId", viewerSeat.participationId(), "expectedRevision", 0,
        "tableProp", "LAPTOP_BLACK"));
    assertThat(send("PATCH", url, staleSelection, viewer).statusCode()).isEqualTo(409);

    String clear = objectMapper.writeValueAsString(Map.of("participationId", seat.participationId(),
        "expectedRevision", placed.path("revision").asLong(), "tableProp", "NONE"));
    assertNoContent(send("PATCH", url, clear, owner));
    JsonNode cleared = viewerEvents.next("removed laptop");
    assertThat(roomMemberUpdateData(cleared, seat).path("tableProp").asString()).isEqualTo("NONE");

    String tablet = objectMapper.writeValueAsString(Map.of("participationId", seat.participationId(),
        "expectedRevision", cleared.path("revision").asLong(), "tableProp", "TABLET_WHITE"));
    assertNoContent(send("PATCH", url, tablet, owner));
    JsonNode tabletEvent = viewerEvents.next("shared white tablet");
    assertThat(roomMemberUpdateData(tabletEvent, seat).path("tableProp").asString()).isEqualTo("TABLET_WHITE");
    assertThat(findPublicParticipant(getData(roomStateUrl(roomId), viewer), owner.guestId())
        .path("tableProp").asString()).isEqualTo("TABLET_WHITE");

    String replace = objectMapper.writeValueAsString(Map.of("participationId", seat.participationId(),
        "expectedRevision", tabletEvent.path("revision").asLong(), "tableProp", "LAPTOP_GOLD"));
    assertNoContent(send("PATCH", url, replace, owner));
    JsonNode goldEvent = viewerEvents.next("gold laptop");
    assertThat(roomMemberUpdateData(goldEvent, seat)
        .path("tableProp").asString()).isEqualTo("LAPTOP_GOLD");
    assertThat(findPublicParticipant(getData(roomStateUrl(roomId), viewer), owner.guestId())
        .path("tableProp").asString()).isEqualTo("LAPTOP_GOLD");
    JsonNode latest = goldEvent;
    for (String tableProp : List.of("LAPTOP_SILVER", "TABLET_SILVER", "TABLET_ROSE_GOLD",
        "WORKBOOK", "NOTEBOOK", "LEGAL_PAD", "BOOK_RED", "BOOK_YELLOW", "BOOK_GREEN", "BOOK_BLUE")) {
      String propSelection = objectMapper.writeValueAsString(Map.of("participationId", seat.participationId(),
          "expectedRevision", latest.path("revision").asLong(), "tableProp", tableProp));
      assertNoContent(send("PATCH", url, propSelection, owner));
      latest = viewerEvents.next("shared " + tableProp);
      assertThat(roomMemberUpdateData(latest, seat).path("tableProp").asString()).isEqualTo(tableProp);
      assertThat(findPublicParticipant(getData(roomStateUrl(roomId), viewer), owner.guestId())
          .path("tableProp").asString()).isEqualTo(tableProp);
    }

    assertThat(send("PATCH", ROOM_SEAT_URL, seatSelection(seat, 3), owner).statusCode())
        .isEqualTo(200);
    assertThat(roomMemberUpdateData(viewerEvents.next("moved with clean table"), seat)
        .path("tableProp").asString()).isEqualTo("NONE");
  }

  @Test
  void sharesCoffeeProgressAcrossEventsAndRoomSnapshots() throws Exception {
    GuestSession owner = signUp("CupOwner");
    GuestSession viewer = signUp("CupPeer");
    long roomId = roomManager.generateRoom().getRoomId();
    var seat = new RoomParticipant(UUID.randomUUID(), owner.guestId(), roomId, 0, NOW);
    roomManager.addParticipation(seat);
    roomManager.addParticipation(new RoomParticipant(UUID.randomUUID(), viewer.guestId(), roomId, 1, NOW));
    JsonFrames viewerEvents = subscribeToRoom(openSession(viewer), roomId);
    String url = ROOM_MEMBERSHIP_URL + "/coffee";
    String running = objectMapper.writeValueAsString(Map.of("participationId", seat.participationId(),
        "remainingMs", 900_000, "drainingMs", 600_000));

    assertThat(send("PATCH", url, running, null).statusCode()).isEqualTo(401);
    assertThat(send("PATCH", url, running, viewer).statusCode()).isEqualTo(409);
    assertNoContent(send("PATCH", url, running, owner));
    JsonNode shared = roomMemberUpdateData(viewerEvents.next("running coffee"), seat).path("coffee");
    assertThat(shared.path("remainingMs").asLong()).isEqualTo(900_000);
    assertThat(shared.path("drainingMs").asLong()).isEqualTo(600_000);

    roomTestClock.set(NOW.plusSeconds(30));
    JsonNode elapsed = findPublicParticipant(getData(roomStateUrl(roomId), viewer), owner.guestId())
        .path("coffee");
    assertThat(elapsed.path("remainingMs").asLong()).isEqualTo(870_000);
    assertThat(elapsed.path("drainingMs").asLong()).isEqualTo(570_000);

    String paused = objectMapper.writeValueAsString(Map.of("participationId", seat.participationId(),
        "remainingMs", 870_000, "drainingMs", 0));
    assertNoContent(send("PATCH", url, paused, owner));
    JsonNode stopped = roomMemberUpdateData(viewerEvents.next("paused coffee"), seat).path("coffee");
    assertThat(stopped.path("drainingMs").asLong()).isZero();
    assertThat(send("PATCH", ROOM_SEAT_URL, seatSelection(seat, 3), owner).statusCode()).isEqualTo(200);
    roomTestClock.set(NOW.plusSeconds(60));
    JsonNode still = findPublicParticipant(getData(roomStateUrl(roomId), viewer), owner.guestId())
        .path("coffee");
    assertThat(still.path("remainingMs").asLong()).isEqualTo(870_000);
    assertThat(still.path("drainingMs").asLong()).isZero();
  }

  @Test
  void onlyOneGuestCanMoveToTheSameFreeSeat() throws Exception {
    GuestSession first = signUp("좌석동시선택첫째");
    GuestSession second = signUp("좌석동시선택둘째");
    long roomId = roomManager.generateRoom().getRoomId();
    var firstSeat = new RoomParticipant(UUID.randomUUID(), first.guestId(), roomId, 0, NOW);
    var secondSeat = new RoomParticipant(UUID.randomUUID(), second.guestId(), roomId, 1, NOW);
    roomManager.addParticipation(firstSeat);
    roomManager.addParticipation(secondSeat);

    var firstResult = http.sendAsync(request("PATCH", ROOM_SEAT_URL, seatSelection(firstSeat, 3), first),
        HttpResponse.BodyHandlers.ofString());
    var secondResult = http.sendAsync(request("PATCH", ROOM_SEAT_URL, seatSelection(secondSeat, 3), second),
        HttpResponse.BodyHandlers.ofString());
    assertThat(List.of(firstResult.get(10, SECONDS).statusCode(), secondResult.get(10, SECONDS).statusCode()))
        .containsExactlyInAnyOrder(200, 409);

    var seats = roomManager.findParticipantsByRoomId(roomId);
    assertThat(seats).hasSize(2);
    assertThat(seats.values().stream().filter(p -> p.seatIndex() == 2)).hasSize(1);
    assertThat(seats.values().stream().map(RoomParticipant::seatIndex)).doesNotHaveDuplicates();
  }

  private String seatSelection(RoomParticipant participant, Number seatNumber) {
    return """
        {"participationId":"%s","seatNumber":%s}
        """.formatted(participant.participationId(), seatNumber);
  }

  @Test
  void participantNotebookKeepsTaskSharingIndependentAndChecksTheCurrentSeat() throws Exception {
    GuestSession viewer = signUp("공책조회자");
    GuestSession owner = signUp("공책소유자");
    GuestSession solo = signUp("공책개인모드");
    joinRoom(viewer);
    joinRoom(owner);
    RoomParticipant seat = roomManager.findParticipation(owner.guestId()).orElseThrow();
    String path = "/api/v1/rooms/" + seat.roomId() + "/participants/"
        + seat.participationId() + "/profile";
    LocalDate previousMonth = SEOUL_TODAY.withDayOfMonth(1).minusMonths(1);
    jdbcTemplate.update("""
        insert into daily_focus
          (guest_id, focus_date, total_focus_ms, created_at, last_modified_at)
        values (?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
        """, owner.guestId(), previousMonth, 900_000L);

    // 공개 목록에 항목이 없으면 빈 배열과 0건으로 내려간다.
    JsonNode empty = getData(path, viewer).path("todayTasks");
    assertThat(empty.path("incomplete").isEmpty()).isTrue();
    assertThat(empty.path("completedCount").asInt()).isZero();

    long completed = createAndSelectTodo(owner, "오늘 완료");
    assertThat(send("PUT", TODOS_URL + "/" + completed + "/completion", null, owner).statusCode())
        .isEqualTo(200);
    createAndSelectTodo(owner, "오늘 미완료");
    createAndSelectTodo(owner, "현재 비공개 후보");
    assertThat(send("POST", TIMER_URL + "/actions", """
        {"action":"START"}
        """, owner).statusCode()).isEqualTo(200);
    roomTestClock.set(NOW.plusSeconds(8));

    JsonNode publicProfile = getData(path, viewer);
    assertThat(publicProfile.path("profile").path("nickname").asString()).isEqualTo("공책소유자");
    assertThat(publicProfile.path("timer").path("status").asString()).isEqualTo("RUNNING");
    assertThat(publicProfile.path("visitStartedAt").asString()).isEqualTo(NOW.toString());
    assertThat(publicProfile.path("visitFocusMs").asLong()).isEqualTo(8_000L);
    JsonNode dailyFocus = publicProfile.path("dailyFocus");
    assertThat(dailyFocus.get(0).path("date").asString()).isEqualTo(previousMonth.toString());
    assertThat(dailyFocus.get(0).path("focusMs").asLong()).isEqualTo(900_000L);
    JsonNode lastDay = dailyFocus.get(dailyFocus.size() - 1);
    assertThat(lastDay.path("date").asString()).isEqualTo(SEOUL_TODAY.toString());
    assertThat(lastDay.path("focusMs").asLong()).isEqualTo(8_000L);
    assertThat(publicProfile.path("currentTaskTitle").asString()).isEqualTo("현재 비공개 후보");
    JsonNode today = publicProfile.path("todayTasks");
    assertThat(today.path("incompleteCount").asInt()).isEqualTo(1);
    assertThat(today.path("incomplete").get(0).path("title").asString()).isEqualTo("오늘 미완료");
    assertThat(today.path("completedCount").asInt()).isEqualTo(1);
    assertThat(today.path("completed").get(0).path("title").asString()).isEqualTo("오늘 완료");

    setTaskSharing(owner, false);
    JsonNode listOnly = getData(path, viewer);
    assertThat(listOnly.has("currentTaskTitle")).isFalse();
    assertThat(listOnly.path("todayTasks")).isEqualTo(today);

    assertThat(send("PATCH", DISPLAY_SETTINGS_URL,
        """
        {"shareCurrentTask":true,"shareTodayTasks":false}
        """, owner).statusCode()).isEqualTo(200);
    JsonNode currentOnly = getData(path, viewer);
    assertThat(currentOnly.path("shareTodayTasks").asBoolean()).isFalse();
    assertThat(currentOnly.has("todayTasks")).isFalse();
    assertThat(currentOnly.path("dailyFocus")).isEqualTo(dailyFocus);
    assertThat(currentOnly.path("currentTaskTitle").asString()).isEqualTo("현재 비공개 후보");
    HttpResponse<String> revisit = send("POST", "/api/v1/guests/me", null, owner);
    assertThat(objectMapper.readTree(revisit.body()).path("data").path("guestSettings")
        .path("shareTodayTasks").asBoolean()).isFalse();

    assertThat(send("HEAD", path, null, null).statusCode()).isEqualTo(401);
    assertThat(send("GET", path, null, solo).statusCode()).isEqualTo(403);
    assertNoContent(send("DELETE", ROOM_MEMBERSHIP_URL, null, owner));
    joinRoom(owner);
    assertThat(send("GET", path, null, viewer).statusCode()).isEqualTo(403);
  }

  @Test
  void exposesSharedTaskTitleDuringPauseAndBreak() throws Exception {
    GuestSession viewer = signUp("휴식제목조회자");
    GuestSession owner = signUp("휴식제목소유자");
    joinRoom(viewer);
    joinRoom(owner);
    long roomId = roomManager.findParticipation(owner.guestId()).orElseThrow().roomId();
    createAndSelectTodo(owner);

    assertThat(send("POST", TIMER_URL + "/actions", """
        {"action":"START"}
        """, owner).statusCode()).isEqualTo(200);
    UUID focusInterval = timerStore.find(owner.guestId()).orElseThrow().intervalId();
    assertThat(send("POST", TIMER_URL + "/actions", """
        {"action":"PAUSE","intervalId":"%s"}
        """.formatted(focusInterval), owner).statusCode()).isEqualTo(200);

    JsonNode paused = findPublicParticipant(getData(roomStateUrl(roomId), viewer), owner.guestId());
    assertThat(paused.path("timer").path("status").asString()).isEqualTo("PAUSED");
    assertThat(paused.path("currentTaskTitle").asString()).isEqualTo("집중할 일");

    assertThat(send("POST", TIMER_URL + "/actions", """
        {"action":"SKIP","intervalId":"%s"}
        """.formatted(focusInterval), owner).statusCode()).isEqualTo(200);

    JsonNode resting = findPublicParticipant(getData(roomStateUrl(roomId), viewer), owner.guestId());
    assertThat(resting.path("timer").path("phase").asString()).isEqualTo("SHORT_BREAK");
    assertThat(resting.path("timer").path("status").asString()).isEqualTo("RUNNING");
    assertThat(resting.path("currentTaskTitle").asString()).isEqualTo("집중할 일");

    UUID breakInterval = timerStore.find(owner.guestId()).orElseThrow().intervalId();
    assertThat(send("POST", TIMER_URL + "/actions", """
        {"action":"STOP","intervalId":"%s"}
        """.formatted(breakInterval), owner).statusCode()).isEqualTo(200);
  }

  @Test
  void keepsTaskSharingOffAcrossReplacementReselectionRevisitAndModeChanges() throws Exception {
    GuestSession viewer = signUp("비공개조회자");
    GuestSession owner = signUp("비공개소유자");
    joinRoom(viewer);
    joinRoom(owner);
    long roomId = roomManager.findParticipation(owner.guestId()).orElseThrow().roomId();
    createAndSelectTodo(owner);
    assertThat(getPublicTaskTitle(roomId, viewer, owner).asString()).isEqualTo("집중할 일");
    setTaskSharing(owner, false);

    long replacementId = createAndSelectTodo(owner, "교체한 할 일");
    assertThat(getPublicTaskTitle(roomId, viewer, owner).isNull()).as("항목 교체 후").isTrue();
    selectCurrentTodo(owner, replacementId);
    assertThat(getPublicTaskTitle(roomId, viewer, owner).isNull()).as("같은 항목 재선택 후").isTrue();

    HttpResponse<String> revisit = send("POST", "/api/v1/guests/me", null, owner);
    assertThat(revisit.statusCode()).isEqualTo(200);
    JsonNode sharing = objectMapper.readTree(revisit.body())
        .path("data").path("guestSettings").path("shareCurrentTask");
    assertThat(sharing.isBoolean()).isTrue();
    assertThat(sharing.asBoolean()).isFalse();
    assertThat(getPublicTaskTitle(roomId, viewer, owner).isNull()).as("재방문 후").isTrue();

    assertNoContent(send("DELETE", ROOM_MEMBERSHIP_URL, null, owner));
    assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, owner));
    joinRoom(owner);
    assertThat(getPublicTaskTitle(roomId, viewer, owner).isNull()).as("공동 모드 재입장 후").isTrue();

    setTaskSharing(owner, true);
    assertThat(getPublicTaskTitle(roomId, viewer, owner).asString()).isEqualTo("교체한 할 일");
  }

  @Test
  void publishesTitleRemovalAfterCommitAndSkipsRepeatedRequests() throws Exception {
    GuestSession viewer = signUp("제목통지조회자");
    GuestSession owner = signUp("제목통지소유자");
    GuestSession outsider = signUp("제목통지다른방");
    joinRoom(viewer);
    joinRoom(owner);
    RoomParticipant participant = roomManager.findParticipation(owner.guestId()).orElseThrow();
    long roomId = participant.roomId();
    long todoId = createAndSelectTodo(owner);
    assertThat(getPublicTaskTitle(roomId, viewer, owner).asString()).isEqualTo("집중할 일");

    StompSession viewerTab = openSession(viewer);
    JsonFrames viewerEvents = subscribeToRoom(viewerTab, roomId);
    Room otherRoom = roomManager.generateRoom();
    roomManager.addParticipation(new RoomParticipant(
        UUID.randomUUID(), outsider.guestId(), otherRoom.getRoomId(), 0, NOW));
    StompSession outsideTab = openSession(outsider);
    JsonFrames outsideEvents = subscribeToRoom(outsideTab, otherRoom.getRoomId());

    BlockingQueue<CommittedTaskState> statesAtPublication = new LinkedBlockingQueue<>();
    ChannelInterceptor commitProbe = observeCommittedRoomUpdate(roomId, () -> jdbcTemplate.queryForObject("""
        SELECT s.share_current_task, g.current_todo_id
        FROM guest g JOIN guest_setting s ON s.guest_id = g.guest_id
        WHERE g.guest_id = ?
        """, (row, index) -> new CommittedTaskState(row.getBoolean(1), row.getObject(2, Long.class)),
        owner.guestId()), statesAtPublication);
    brokerChannel.addInterceptor(commitProbe);
    try {
      setTaskSharing(owner, false);
      assertTitleRemoval(viewerEvents.next("공개 설정 OFF 통지"), participant);
      assertThat(statesAtPublication.poll()).isEqualTo(new CommittedTaskState(false, todoId));
      assertThat(getPublicTaskTitle(roomId, viewer, owner).isNull()).isTrue();

      setTaskSharing(owner, false);
      awaitSubscriptionProbe(viewerTab);
      assertThat(viewerEvents.messages).as("공개 설정 OFF 재요청 통지").isEmpty();
      assertThat(statesAtPublication).isEmpty();

      // 같은 할 일이 여전히 선택되어 있고, 다시 공개하면 제목을 조회할 수 있다.
      setTaskSharing(owner, true);
      assertTaskSharingUpdate(viewerEvents.next("현재 할 일 공개 ON 통지"), participant, true, true);
      assertThat(statesAtPublication.poll()).isEqualTo(new CommittedTaskState(true, todoId));
      assertThat(getPublicTaskTitle(roomId, viewer, owner).asString()).isEqualTo("집중할 일");

      assertNoContent(send("DELETE", TODOS_URL + "/current", null, owner));
      assertTitleRemoval(viewerEvents.next("현재 할 일 선택 해제 통지"), participant);
      assertThat(statesAtPublication.poll()).isEqualTo(new CommittedTaskState(true, null));
      assertThat(getPublicTaskTitle(roomId, viewer, owner).isNull()).isTrue();

      assertNoContent(send("DELETE", TODOS_URL + "/current", null, owner));
      awaitSubscriptionProbe(viewerTab);
      awaitSubscriptionProbe(outsideTab);
      assertThat(viewerEvents.messages).as("빈 슬롯 해제 재요청 통지").isEmpty();
      assertThat(statesAtPublication).isEmpty();

      selectCurrentTodo(owner, todoId);
      assertThat(getPublicTaskTitle(roomId, viewer, owner).asString()).isEqualTo("집중할 일");
      assertThat(send("PUT", TODOS_URL + "/" + todoId + "/completion", null, owner).statusCode())
          .isEqualTo(200);
      assertTitleRemoval(viewerEvents.next("현재 할 일 완료 통지"), participant);
      assertThat(statesAtPublication.poll()).isEqualTo(new CommittedTaskState(true, null));

      long deletedTodoId = createAndSelectTodo(owner);
      assertThat(getPublicTaskTitle(roomId, viewer, owner).asString()).isEqualTo("집중할 일");
      assertNoContent(send("DELETE", TODOS_URL + "/" + deletedTodoId, null, owner));
      assertTitleRemoval(viewerEvents.next("현재 할 일 삭제 통지"), participant);
      assertThat(statesAtPublication.poll()).isEqualTo(new CommittedTaskState(true, null));

      awaitSubscriptionProbe(viewerTab);
      awaitSubscriptionProbe(outsideTab);
      assertThat(viewerEvents.messages).as("완료·삭제 후 추가 제목 제거 통지").isEmpty();
      assertThat(statesAtPublication).isEmpty();
      assertThat(outsideEvents.messages).as("다른 방 제목 제거 통지").isEmpty();
    } finally {
      brokerChannel.removeInterceptor(commitProbe);
    }
  }

  @Test
  void publishesCommittedTaskSharingOnlyToTheCurrentRoom() throws Exception {
    GuestSession owner = signUp("공책통지소유자");
    GuestSession viewer = signUp("공책통지같은방");
    RoomUpdateSubscriptions subscriptions = subscribeToRoomUpdates(owner, viewer, signUp("공책통지다른방"));
    RoomParticipant participant = subscriptions.participant();
    String notebookPath = "/api/v1/rooms/" + participant.roomId() + "/participants/"
        + participant.participationId() + "/profile";
    createAndSelectTodo(owner);
    setTaskSharing(owner, false);
    assertTitleRemoval(subscriptions.sameRoomEvents().next("현재 할 일 공개 OFF 통지"), participant);

    BlockingQueue<List<Boolean>> committedSettings = new LinkedBlockingQueue<>();
    ChannelInterceptor commitProbe = observeCommittedRoomUpdate(participant.roomId(),
        () -> jdbcTemplate.queryForObject("""
            SELECT share_current_task, share_today_tasks FROM guest_setting WHERE guest_id = ?
            """, (row, index) -> List.of(row.getBoolean(1), row.getBoolean(2)), owner.guestId()),
        committedSettings);
    brokerChannel.addInterceptor(commitProbe);
    try {
      new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
        guestSettingService.updateTaskSharing(owner.guestId(), true, false);
        assertThat(committedSettings).isEmpty();
        status.setRollbackOnly();
      });
      awaitSubscriptionProbe(subscriptions.sameRoomTab());
      assertThat(subscriptions.sameRoomEvents().messages).as("롤백 시 통지").isEmpty();
      JsonNode unchanged = getData(notebookPath, viewer);
      assertThat(unchanged.path("shareCurrentTask").asBoolean()).isFalse();
      assertThat(unchanged.path("shareTodayTasks").asBoolean()).isTrue();

      assertThat(send("PATCH", DISPLAY_SETTINGS_URL, """
          {"shareCurrentTask":true,"shareTodayTasks":false}
          """, owner).statusCode()).isEqualTo(200);
      JsonNode first = subscriptions.sameRoomEvents().next("현재 할 일 공개 ON·오늘 목록 공개 OFF 통지");
      assertTaskSharingUpdate(first, participant, true, false);
      assertThat(committedSettings.poll()).isEqualTo(List.of(true, false));
      JsonNode currentOnly = getData(notebookPath, viewer);
      assertThat(currentOnly.path("currentTaskTitle").asString()).isEqualTo("집중할 일");
      assertThat(currentOnly.has("todayTasks")).isFalse();

      assertThat(send("PATCH", DISPLAY_SETTINGS_URL, """
          {"shareTodayTasks":true}
          """, owner).statusCode()).isEqualTo(200);
      JsonNode second = subscriptions.sameRoomEvents().next("오늘 목록 공개 ON 통지");
      assertTaskSharingUpdate(second, participant, true, true);
      assertThat(second.path("revision").asLong()).isEqualTo(first.path("revision").asLong() + 1);
      assertThat(committedSettings.poll()).isEqualTo(List.of(true, true));
      assertThat(getData(notebookPath, viewer).path("todayTasks").isObject()).isTrue();

      assertThat(send("PATCH", DISPLAY_SETTINGS_URL, """
          {"shareTodayTasks":true}
          """, owner).statusCode()).isEqualTo(200);
      awaitSubscriptionProbe(subscriptions.sameRoomTab());
      awaitSubscriptionProbe(subscriptions.otherRoomTab());
      assertThat(committedSettings).isEmpty();
      assertThat(subscriptions.sameRoomEvents().messages).as("중복 공개 설정 통지").isEmpty();
      assertThat(subscriptions.otherRoomEvents().messages).as("다른 방 공개 설정 통지").isEmpty();
    } finally {
      brokerChannel.removeInterceptor(commitProbe);
    }
  }

  @Test
  void publishesConfirmedTimerTransitionsOnlyToTheCurrentRoom() throws Exception {
    GuestSession owner = signUp("타이머통지당사자");
    assertThat(send("PATCH", TIMER_SETTINGS_URL, """
        {"autoTransition":false}
        """, owner).statusCode()).isEqualTo(200);
    RoomUpdateSubscriptions subscriptions = subscribeToRoomUpdates(owner,
        signUp("타이머통지같은방"), signUp("타이머통지다른방"));
    RoomParticipant participant = subscriptions.participant();
    JsonFrames roomEvents = subscriptions.sameRoomEvents();
    StompSession ownerTab = openSession(owner);
    JsonFrames personalTimer = new JsonFrames();
    ownerTab.subscribe("/user/queue/timer", personalTimer);
    ownerTab.send("/app/timer/test", new byte[0]);
    assertThat(personalTimer.next("개인 타이머 구독 확인").path("type").asString()).isEqualTo("TIMER_TEST");
    var runningTimers = meterRegistry.get("timers.running").gauge();
    assertThat(runningTimers.value()).as("시작 전 실행 중 타이머 수").isZero();

    assertThat(send("POST", TIMER_URL + "/actions", """
        {"action":"START"}
        """, owner).statusCode()).isEqualTo(200);
    assertThat(runningTimers.value()).as("시작 후 실행 중 타이머 수").isEqualTo(1.0);
    TimerState running = timerStore.find(owner.guestId()).orElseThrow();
    JsonNode runningUpdate = roomMemberUpdateData(roomEvents.next("방 실행 통지"), participant).path("timer");
    assertThat(runningUpdate.path("status").asString()).isEqualTo("RUNNING");
    assertThat(runningUpdate.path("phase").asString()).isEqualTo("FOCUS");
    assertThat(runningUpdate.path("endsAt").asString()).isEqualTo(running.endsAt().toString());
    assertThat(personalTimer.next("개인 실행 통지").path("data").path("next").isNull()).isTrue();

    assertThat(send("PATCH", TIMER_SETTINGS_URL, """
        {"autoTransition":true}
        """, owner).statusCode()).isEqualTo(200);
    JsonNode preview = personalTimer.next("개인 자동 전환 예고");
    assertThat(preview.path("type").asString()).isEqualTo("TIMER_STATE_CHANGED");
    assertThat(preview.path("data").path("next").path("phase").asString()).isEqualTo("SHORT_BREAK");
    assertThat(timerStore.find(owner.guestId())).contains(running);
    awaitSubscriptionProbe(subscriptions.sameRoomTab());
    assertThat(roomEvents.messages).as("예고만 변경된 경우의 방 통지").isEmpty();

    assertThat(send("POST", TIMER_URL + "/actions", """
        {"action":"PAUSE","intervalId":"%s"}
        """.formatted(running.intervalId()), owner).statusCode()).isEqualTo(200);
    JsonNode pausedUpdate = roomMemberUpdateData(roomEvents.next("방 일시정지 통지"), participant).path("timer");
    assertThat(pausedUpdate.path("status").asString()).isEqualTo("PAUSED");
    assertThat(pausedUpdate.path("remainingMs").asLong()).isEqualTo(running.durationMs());
    assertThat(runningTimers.value()).as("일시정지 후 실행 중 타이머 수").isZero();

    assertThat(send("POST", TIMER_URL + "/actions", """
        {"action":"RESUME","intervalId":"%s"}
        """.formatted(running.intervalId()), owner).statusCode()).isEqualTo(200);
    JsonNode resumedUpdate = roomMemberUpdateData(roomEvents.next("방 재개 통지"), participant).path("timer");
    assertThat(resumedUpdate.path("status").asString()).isEqualTo("RUNNING");
    assertThat(runningTimers.value()).as("재개 후 실행 중 타이머 수").isEqualTo(1.0);

    assertThat(send("POST", TIMER_URL + "/actions", """
        {"action":"STOP","intervalId":"%s"}
        """.formatted(running.intervalId()), owner).statusCode()).isEqualTo(200);
    JsonNode readyUpdate = roomMemberUpdateData(roomEvents.next("방 대기 통지"), participant).path("timer");
    assertThat(readyUpdate.path("status").asString()).isEqualTo("READY");
    assertThat(readyUpdate.path("endsAt").isNull()).isTrue();
    assertThat(runningTimers.value()).as("중지 후 실행 중 타이머 수").isZero();
    awaitSubscriptionProbe(subscriptions.sameRoomTab());
    awaitSubscriptionProbe(subscriptions.otherRoomTab());
    assertThat(roomEvents.messages).as("같은 방 중복 타이머 통지").isEmpty();
    assertThat(subscriptions.otherRoomEvents().messages).as("다른 방 타이머 통지").isEmpty();
  }

  @Test
  void publishesCommittedProfileOnlyToTheCurrentRoomAndSkipsUnchangedProfile() throws Exception {
    GuestSession owner = signUp("프로필통지당사자");
    RoomUpdateSubscriptions subscriptions = subscribeToRoomUpdates(owner,
        signUp("프로필통지같은방"), signUp("프로필통지다른방"));
    RoomParticipant participant = subscriptions.participant();
    String request = """
        {"nickname":"변경된공개프로필","characterType":"Default_Female","drinkType":"CafeLatte_ICE"}
        """;
    JsonNode expectedProfile = objectMapper.readTree(request);
    BlockingQueue<List<String>> profilesAtPublication = new LinkedBlockingQueue<>();
    ChannelInterceptor commitProbe = observeCommittedRoomUpdate(participant.roomId(),
        () -> jdbcTemplate.queryForObject("""
            SELECT nickname, character_type, drink_type FROM guest WHERE guest_id = ?
            """, (row, index) -> List.of(row.getString(1), row.getString(2), row.getString(3)),
            owner.guestId()), profilesAtPublication);
    brokerChannel.addInterceptor(commitProbe);
    try {
      HttpResponse<String> updated = send("PATCH", PROFILE_URL, request, owner);
      assertThat(updated.statusCode()).isEqualTo(200);
      assertThat(objectMapper.readTree(updated.body()).path("data")).isEqualTo(expectedProfile);

      JsonNode update = subscriptions.sameRoomEvents().next("커밋된 공개 프로필 통지");
      assertThat(roomMemberUpdateData(update, participant).path("profile")).isEqualTo(expectedProfile);
      assertThat(profilesAtPublication.poll())
          .containsExactly("변경된공개프로필", "Default_Female", "CafeLatte_ICE");
      JsonNode roomState = getData(roomStateUrl(participant.roomId()), owner);
      assertThat(findPublicParticipant(roomState, owner.guestId()).path("profile"))
          .isEqualTo(expectedProfile);

      assertThat(send("PATCH", PROFILE_URL, request, owner).statusCode()).isEqualTo(200);
      awaitSubscriptionProbe(subscriptions.sameRoomTab());
      awaitSubscriptionProbe(subscriptions.otherRoomTab());
      assertThat(profilesAtPublication).as("프로필 재저장 후 브로커 발행").isEmpty();
      assertThat(subscriptions.sameRoomEvents().messages).as("같은 프로필 재저장 통지").isEmpty();
      assertThat(subscriptions.otherRoomEvents().messages).as("다른 방 프로필 통지").isEmpty();
    } finally {
      brokerChannel.removeInterceptor(commitProbe);
    }
  }

  @Test
  void hidesTitleWhenCurrentSlotReferencesACompletedOrForeignTodo() throws Exception {
    GuestSession viewer = signUp("유효항목조회자");
    GuestSession owner = signUp("유효항목소유자");
    joinRoom(viewer);
    joinRoom(owner);
    long roomId = roomManager.findParticipation(owner.guestId()).orElseThrow().roomId();
    long completedTodo = createAndSelectTodo(owner);
    assertThat(send("PUT", TODOS_URL + "/" + completedTodo + "/completion", null, owner)
        .statusCode()).isEqualTo(200);
    long foreignTodo = createAndSelectTodo(viewer);

    // 슬롯에 잘못된 참조가 남아도 조회 시점에 선택된 항목의 소유권과 완료 상태를 검증한다.
    for (long invalidTodo : List.of(completedTodo, foreignTodo)) {
      assertThat(jdbcTemplate.update("UPDATE guest SET current_todo_id = ? WHERE guest_id = ?",
          invalidTodo, owner.guestId())).isEqualTo(1);
      assertThat(getPublicTaskTitle(roomId, viewer, owner).isNull()).isTrue();
    }
  }

  @Test
  void releasesSeatAndRemovesEmptyRoomWhilePreservingStudyState() throws Exception {
    GuestSession guest = signUp("개인모드전환");
    GuestSession other = signUp("방에남는게스트");
    assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, guest));
    StudyState soloStudy = prepareStudyState(guest);
    assertRoomMetrics(0, 0);

    joinRoom(guest);
    assertRoomMetrics(1, 1);
    assertThat(getData(ROOM_MEMBERSHIP_URL, guest).path("mode").asString()).isEqualTo("SHARED");
    assertThat(readStudyState(guest)).as("공동 입장 직후 공부 상태").isEqualTo(soloStudy);

    joinRoom(other);
    assertRoomMetrics(1, 2);
    long roomId = roomManager.findParticipation(guest.guestId()).orElseThrow().roomId();
    assertThat(roomManager.findParticipantsByRoomId(roomId))
        .containsOnlyKeys(guest.guestId(), other.guestId());
    JsonNode otherMembership = getData(ROOM_MEMBERSHIP_URL, other);

    assertNoContent(send("DELETE", ROOM_MEMBERSHIP_URL, null, guest));
    assertRoomMetrics(1, 1);

    assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, guest));
    assertThat(readStudyState(guest)).as("개인 모드 복귀 직후 공부 상태").isEqualTo(soloStudy);
    assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();
    assertThat(roomManager.findParticipantsByRoomId(roomId)).containsOnlyKeys(other.guestId());
    assertThat(roomManager.findRoomByGuestId(other.guestId()).map(Room::getRoomId))
        .contains(roomId);
    assertThat(getData(ROOM_MEMBERSHIP_URL, other)).isEqualTo(otherMembership);

    assertNoContent(send("DELETE", ROOM_MEMBERSHIP_URL, null, other));
    assertRoomMetrics(0, 0);
    assertThat(roomManager.findParticipantsByRoomId(roomId)).isEmpty();
    assertThat(roomManager.findAvailableRoom(ignored -> false)).isEmpty();
    assertNoContent(send("DELETE", ROOM_MEMBERSHIP_URL, null, guest));
  }

  @Test
  void preservesPausedTimerAcrossRoomModeChanges() throws Exception {
    GuestSession guest = signUp("일시정지모드전환");
    assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, guest));
    TimerState running = prepareStudyState(guest).storedTimer();
    HttpResponse<String> pause = send("POST", TIMER_URL + "/actions", """
        {"action":"PAUSE","intervalId":"%s"}
        """.formatted(running.intervalId()), guest);
    assertThat(pause.statusCode()).isEqualTo(200);
    StudyState paused = readStudyState(guest);
    assertThat(paused.timer().path("status").asString()).isEqualTo("PAUSED");
    assertThat(paused.timer().path("remainingMs").asLong())
        .isEqualTo(Duration.ofMinutes(25).minusSeconds(45).toMillis());

    joinRoom(guest);

    assertThat(getData(ROOM_MEMBERSHIP_URL, guest).path("mode").asString()).isEqualTo("SHARED");
    assertThat(readStudyState(guest)).as("공동 입장 직후 일시정지 상태").isEqualTo(paused);

    assertNoContent(send("DELETE", ROOM_MEMBERSHIP_URL, null, guest));

    assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, guest));
    assertThat(readStudyState(guest)).as("개인 모드 복귀 직후 일시정지 상태").isEqualTo(paused);
  }

  @Test
  void allowsOwnRoomSubscriptionAndRejectsAnotherRoom() throws Exception {
    GuestSession member = signUp("방구독본인");
    GuestSession other = signUp("방구독타인");
    joinRoom(member);
    long roomId = roomManager.findParticipation(member.guestId()).orElseThrow().roomId();
    Room otherRoom = roomManager.generateRoom();
    roomManager.addParticipation(new RoomParticipant(
        UUID.randomUUID(), other.guestId(), otherRoom.getRoomId(), 0, NOW));

    JsonFrames ownRoom = subscribeToRoom(openSession(member), roomId);
    publishRoomProbe(roomId, 1);
    assertThat(ownRoom.next("같은 방 통지").path("sequence").asInt()).isEqualTo(1);

    String otherTopic = roomTopic(otherRoom.getRoomId());
    CompletableFuture<AccessDeniedException> denied = new CompletableFuture<>();
    ChannelInterceptor rejectionProbe =
        inboundRejectionProbe(SimpMessageType.SUBSCRIBE, otherTopic, denied);
    inboundChannel.addInterceptor(0, rejectionProbe);
    try {
      openSession(member).subscribe(otherTopic, new JsonFrames());
      assertThat(denied.get(5, SECONDS)).hasMessage("현재 배정된 방만 구독할 수 있습니다.");
    } finally {
      inboundChannel.removeInterceptor(rejectionProbe);
    }
  }

  @ParameterizedTest
  @EnumSource(value = SimpMessageType.class, names = {"SUBSCRIBE", "MESSAGE"})
  void rejectsFramesAtGuestAuthenticationDeadline(SimpMessageType type) throws Exception {
    boolean subscribe = type == SimpMessageType.SUBSCRIBE;
    GuestSession guest = signUp(subscribe ? "만료구독" : "만료전송");
    Instant expiresAt = setNearSessionExpiration(guest);
    roomTestClock.set(expiresAt.minusSeconds(1));
    // CONNECTED 이후 바로 검사해 앞선 구독 해제 프레임이 만료를 먼저 감지하지 않게 한다.
    StompSession session = openSession(guest);

    String destination = subscribe ? "/user/queue/timer" : JOIN_DESTINATION;
    CompletableFuture<AccessDeniedException> denied = new CompletableFuture<>();
    ChannelInterceptor rejectionProbe = inboundRejectionProbe(type, destination, denied);
    inboundChannel.addInterceptor(0, rejectionProbe);
    try {
      roomTestClock.set(expiresAt);
      assertThat(session.isConnected()).isTrue();
      if (subscribe) {
        session.subscribe(destination, new JsonFrames());
      } else {
        session.send(destination, new byte[0]);
      }

      assertThat(denied.get(5, SECONDS)).hasMessage("STOMP 게스트 인증이 만료되었습니다.");
      assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();
      assertThat(jdbcTemplate.queryForObject("select count(*) from guest where guest_id = ?",
          Long.class, guest.guestId())).isEqualTo(1L);
    } finally {
      inboundChannel.removeInterceptor(rejectionProbe);
    }
  }

  @Test
  void suppressesNotificationsToAnExistingSubscriptionAtGuestAuthenticationDeadline() throws Exception {
    GuestSession expiring = signUp("만료통지차단");
    GuestSession active = signUp("만료통지관찰");
    Instant expiresAt = setNearSessionExpiration(expiring);
    roomTestClock.set(expiresAt.minusSeconds(1));
    StompSession expiringTab = joinRoom(expiring).session;
    StompSession activeTab = joinRoom(active).session;
    long roomId = roomManager.findParticipation(expiring.guestId()).orElseThrow().roomId();
    JsonFrames expiringFrames = subscribeToRoom(expiringTab, roomId);
    JsonFrames activeFrames = subscribeToRoom(activeTab, roomId);

    publishRoomProbe(roomId, 1);
    assertThat(expiringFrames.next("만료 전 방 통지").path("sequence").asInt()).isEqualTo(1);
    assertThat(activeFrames.next("유효한 탭의 첫 통지").path("sequence").asInt()).isEqualTo(1);

    roomTestClock.set(expiresAt);
    publishRoomProbe(roomId, 2);
    assertThat(activeFrames.next("유효한 탭의 다음 통지").path("sequence").asInt()).isEqualTo(2);
    assertThat(expiringFrames.messages.poll(300, MILLISECONDS)).as("인증 만료 후 기존 구독").isNull();
  }

  @Test
  void keepsExistingTabAuthorizedWhenRevisitRenewsAuthentication() throws Exception {
    GuestSession guest = signUp("연장된탭인증");
    Instant previousExpiresAt = setNearSessionExpiration(guest);
    roomTestClock.set(previousExpiresAt.minusSeconds(1));
    StompSession session = openSession(guest);
    awaitSubscriptionProbe(session);

    assertThat(send("POST", "/api/v1/guests/me", null, guest).statusCode()).isEqualTo(200);
    roomTestClock.set(previousExpiresAt);

    awaitSubscriptionProbe(session);
  }

  @Test
  void stopsRoomNotificationsAfterSwitchingToSoloOnAnOpenSocket() throws Exception {
    GuestSession leaving = signUp("기존구독퇴장");
    GuestSession remaining = signUp("기존구독유지");
    joinRoom(leaving);
    joinRoom(remaining);
    RoomParticipant leavingSeat = roomManager.findParticipation(leaving.guestId()).orElseThrow();
    long roomId = leavingSeat.roomId();
    assertThat(roomManager.findParticipantsByRoomId(roomId))
        .containsOnlyKeys(leaving.guestId(), remaining.guestId());
    StompSession leavingTab = openSession(leaving);
    JsonFrames leavingMessages = subscribeToRoom(leavingTab, roomId);
    JsonFrames remainingMessages = subscribeToRoom(openSession(remaining), roomId);
    publishRoomProbe(roomId, 1);
    assertThat(leavingMessages.next("퇴장 전 방 통지").path("sequence").asInt()).isEqualTo(1);
    assertThat(remainingMessages.next("남은 참여자의 첫 방 통지").path("sequence").asInt())
        .isEqualTo(1);

    assertNoContent(send("DELETE", ROOM_MEMBERSHIP_URL, null, leaving));
    assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, leaving));
    // 남은 게스트에게 전달된 퇴장 통지를 확인한 뒤, 이어지는 방 메시지도 검증한다.
    JsonNode left = remainingMessages.next("퇴장 통지");
    assertThat(left.path("type").asString()).isEqualTo("ROOM_MEMBER_LEFT");
    assertThat(left.path("data").path("participationId").asString())
        .isEqualTo(leavingSeat.participationId().toString());
    publishRoomProbe(roomId, 2);

    assertThat(remainingMessages.next("퇴장 후 남은 참여자의 방 통지").path("sequence").asInt())
        .isEqualTo(2);
    awaitSubscriptionProbe(leavingTab);
    assertThat(leavingTab.isConnected()).isTrue();
    assertThat(leavingMessages.messages.poll(300, MILLISECONDS)).as("퇴장 후 기존 방 구독").isNull();
  }

  @Test
  void appliesRoomKickOnlyAfterCommitAndKeepsPrivateStudyState() throws Exception {
    GuestSession viewer = signUp("강제퇴장관찰");
    RoomConnection viewerTab = joinRoom(viewer);
    GuestSession guest = signUp("강제퇴장대상");
    StudyState study = prepareStudyState(guest);
    RoomConnection firstTab = joinRoom(guest);
    RoomConnection secondTab = connect(guest);
    RoomParticipant seat = roomManager.findParticipation(guest.guestId()).orElseThrow();
    long roomId = seat.roomId();

    JsonFrames viewerEvents = subscribeToRoom(viewerTab.session, roomId);
    JsonFrames firstRoomEvents = subscribeToRoom(firstTab.session, roomId);
    JsonFrames secondRoomEvents = subscribeToRoom(secondTab.session, roomId);
    JsonFrames firstMembership = firstTab.subscribeToMembership();
    JsonFrames secondMembership = secondTab.subscribeToMembership();
    JsonFrames personalTimer = new JsonFrames();
    firstTab.session.subscribe("/user/queue/timer", personalTimer);
    firstTab.session.send("/app/timer/test", new byte[0]);
    assertThat(personalTimer.next("강제 퇴장 전 개인 타이머 응답").path("type").asString())
        .isEqualTo("TIMER_TEST");

    OperatorAccount admin = createSanctionAdmin();
    TransactionTemplate transaction = new TransactionTemplate(transactionManager);

    transaction.executeWithoutResult(status -> {
      assertThat(applySanction(guest, admin, GuestSanctionType.ROOM_KICK, null).targetParticipationId())
          .isEqualTo(seat.participationId());
      assertThat(roomManager.findParticipation(guest.guestId())).contains(seat);
      assertThat(roomSubscriptionCount(roomId)).isEqualTo(3);
      status.setRollbackOnly();
    });

    assertThat(roomManager.findParticipation(guest.guestId())).contains(seat);
    assertThat(jdbcTemplate.queryForObject(
        "select count(*) from guest_sanction where guest_id = ?", Long.class, guest.guestId())).isZero();
    publishRoomProbe(roomId, 1);
    for (JsonFrames frames : List.of(firstRoomEvents, secondRoomEvents, viewerEvents)) {
      assertThat(frames.next("롤백 후 방 통지").path("sequence").asInt()).isEqualTo(1);
    }

    transaction.executeWithoutResult(status -> {
      assertThat(applySanction(guest, admin, GuestSanctionType.ROOM_KICK, null).targetParticipationId())
          .isEqualTo(seat.participationId());
      assertThat(roomManager.findParticipation(guest.guestId())).contains(seat);
      assertThat(roomSubscriptionCount(roomId)).isEqualTo(3);
    });

    assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();
    assertThat(roomSubscriptionCount(roomId)).isOne();
    assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, guest));
    assertSoloMembership(nextMembership(firstMembership));
    assertSoloMembership(nextMembership(secondMembership));

    JsonNode left = viewerEvents.next("강제 퇴장 후 남은 참여자의 퇴장 통지");
    assertThat(left.path("type").asString()).isEqualTo("ROOM_MEMBER_LEFT");
    assertThat(left.path("data").path("participationId").asString())
        .isEqualTo(seat.participationId().toString());
    publishRoomProbe(roomId, 2);
    assertThat(viewerEvents.next("강제 퇴장 후 남은 참여자의 방 통지").path("sequence").asInt())
        .isEqualTo(2);

    // 퇴장 전에 등록해 둔 타이머 구독으로 다른 탭의 개인 메시지도 계속 받는다.
    secondTab.session.send("/app/timer/test", new byte[0]);
    assertThat(personalTimer.next("강제 퇴장 후 기존 개인 타이머 응답").path("type").asString())
        .isEqualTo("TIMER_TEST");
    assertThat(firstRoomEvents.messages.poll(300, MILLISECONDS)).as("첫 탭의 기존 방 구독").isNull();
    assertThat(secondRoomEvents.messages.poll(300, MILLISECONDS)).as("두 번째 탭의 기존 방 구독").isNull();
    assertThat(readStudyState(guest)).isEqualTo(study);
  }

  @Test
  void keepsRejoinedSeatAndSubscriptionWhenCommittedRoomKickIsDelayed() throws Exception {
    // 빈 좌석을 하나만 남겨 두 입장의 방과 좌석 번호를 같게 맞춘다.
    Room room = seedRoom(Set.of(0));
    GuestSession guest = signUp("강제퇴장재입장");
    RoomConnection tab = joinRoom(guest);
    RoomParticipant original = roomManager.findParticipation(guest.guestId()).orElseThrow();
    assertThat(original.roomId()).isEqualTo(room.getRoomId());
    OperatorAccount admin = createSanctionAdmin();

    CountDownLatch kickCommitted = new CountDownLatch(1);
    CountDownLatch resumeKick = new CountDownLatch(1);
    doAnswer(invocation -> {
      // 커밋 이후 리스너가 현재 배정을 확인하기 직전에 멈춘다.
      kickCommitted.countDown();
      assertThat(resumeKick.await(15, SECONDS)).as("지연된 강제 퇴장 처리 재개").isTrue();
      return invocation.callRealMethod();
    }).when(roomService).onRoomKickApplied(argThat(event -> event.guestId() == guest.guestId()));

    var kick = CompletableFuture.supplyAsync(() -> applySanction(guest, admin, GuestSanctionType.ROOM_KICK, null));
    try {
      assertThat(kickCommitted.await(5, SECONDS)).as("강제 퇴장 커밋 완료").isTrue();
      assertThat(jdbcTemplate.queryForObject(
          "select target_participation_id from guest_sanction where guest_id = ?",
          UUID.class, guest.guestId())).isEqualTo(original.participationId());
      assertThat(roomManager.findParticipation(guest.guestId())).contains(original);

      assertNoContent(send("DELETE", ROOM_MEMBERSHIP_URL, null, guest));
      tab.requestJoin();
      assertThat(tab.nextResult().path("code").asInt()).isEqualTo(200);
      RoomParticipant replacement = roomManager.findParticipation(guest.guestId()).orElseThrow();
      assertThat(replacement.roomId()).isEqualTo(original.roomId());
      assertThat(replacement.seatIndex()).isEqualTo(original.seatIndex());
      assertThat(replacement.participationId()).isNotEqualTo(original.participationId());
      JsonFrames replacementEvents = subscribeToRoom(tab.session, replacement.roomId());

      resumeKick.countDown();
      assertThat(kick.get(5, SECONDS).targetParticipationId()).isEqualTo(original.participationId());
      assertThat(roomManager.findParticipation(guest.guestId())).contains(replacement);
      publishRoomProbe(replacement.roomId(), 1);
      assertThat(replacementEvents.next("지연된 강제 퇴장 후 새 구독의 방 통지").path("sequence").asInt())
          .isEqualTo(1);
    } finally {
      resumeKick.countDown();
    }
  }

  @Test
  void appliesSharedRoomRestrictionOnlyAfterCommitAndKeepsPrivateStudyState() throws Exception {
    RoomConnection viewerTab = joinRoom(signUp("카페제한관찰"));
    GuestSession guest = signUp("카페제한대상");
    StudyState study = prepareStudyState(guest);
    RoomConnection firstTab = joinRoom(guest);
    RoomConnection secondTab = connect(guest);
    RoomParticipant seat = roomManager.findParticipation(guest.guestId()).orElseThrow();
    long roomId = seat.roomId();
    JsonFrames viewerEvents = subscribeToRoom(viewerTab.session, roomId);
    JsonFrames firstRoomEvents = subscribeToRoom(firstTab.session, roomId);
    JsonFrames secondRoomEvents = subscribeToRoom(secondTab.session, roomId);
    JsonFrames firstMembership = firstTab.subscribeToMembership();
    JsonFrames secondMembership = secondTab.subscribeToMembership();
    JsonFrames personalTimer = new JsonFrames();
    firstTab.session.subscribe("/user/queue/timer", personalTimer);
    firstTab.session.send("/app/timer/test", new byte[0]);
    assertThat(personalTimer.next("카페 제한 전 개인 타이머 응답").path("type").asString())
        .isEqualTo("TIMER_TEST");

    OperatorAccount admin = createSanctionAdmin();
    TransactionTemplate transaction = new TransactionTemplate(transactionManager);
    transaction.executeWithoutResult(status -> {
      applySanction(guest, admin, GuestSanctionType.SHARED_ROOM_RESTRICTION, null);
      assertThat(roomManager.findParticipation(guest.guestId())).contains(seat);
      assertThat(roomSubscriptionCount(roomId)).isEqualTo(3);
      status.setRollbackOnly();
    });

    firstTab.requestJoin();
    assertThat(firstTab.nextResult().path("code").asInt()).isEqualTo(200);
    assertThat(roomManager.findParticipation(guest.guestId())).contains(seat);
    publishRoomProbe(roomId, 1);
    for (JsonFrames frames : List.of(viewerEvents, firstRoomEvents, secondRoomEvents)) {
      assertThat(frames.next("제한 롤백 후 방 통지").path("sequence").asInt()).isEqualTo(1);
    }

    transaction.executeWithoutResult(status -> {
      applySanction(guest, admin, GuestSanctionType.SHARED_ROOM_RESTRICTION, null);
      assertThat(roomManager.findParticipation(guest.guestId())).contains(seat);
      assertThat(roomSubscriptionCount(roomId)).isEqualTo(3);
    });

    assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();
    assertThat(roomSubscriptionCount(roomId)).isOne();
    assertSoloMembership(nextMembership(firstMembership));
    assertSoloMembership(nextMembership(secondMembership));
    JsonNode left = viewerEvents.next("카페 제한 커밋 후 퇴장 통지");
    assertThat(left.path("type").asString()).isEqualTo("ROOM_MEMBER_LEFT");
    assertThat(left.path("data").path("participationId").asString()).isEqualTo(seat.participationId().toString());
    assertSharedRoomJoinDenied(secondTab);

    JsonFrames deniedRoomEvents = new JsonFrames();
    secondTab.session.subscribe(roomTopic(roomId), deniedRoomEvents);
    // 같은 탭의 다음 메시지를 처리해야 구독 거부 후에도 연결이 살아 있음을 확인할 수 있다.
    secondTab.session.send("/app/timer/test", new byte[0]);
    assertThat(personalTimer.next("카페 제한 중 기존 개인 타이머 응답").path("type").asString())
        .isEqualTo("TIMER_TEST");
    assertThat(roomSubscriptionCount(roomId)).isOne();
    assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();
    publishRoomProbe(roomId, 2);
    assertThat(viewerEvents.next("카페 제한 후 남은 참여자의 방 통지").path("sequence").asInt()).isEqualTo(2);
    for (JsonFrames frames : List.of(firstRoomEvents, secondRoomEvents, deniedRoomEvents)) {
      assertThat(frames.messages.poll(300, MILLISECONDS)).as("카페 제한 대상 탭의 방 통지").isNull();
    }
    assertThat(readStudyState(guest)).isEqualTo(study);
  }

  @Test
  void allowsSharedRoomRejoinExactlyWhenRestrictionExpires() throws Exception {
    joinRoom(signUp("제한만료관찰"));
    GuestSession guest = signUp("제한만료대상");
    RoomConnection tab = joinRoom(guest);
    RoomParticipant original = roomManager.findParticipation(guest.guestId()).orElseThrow();
    long roomId = original.roomId();
    Instant expiresAt = NOW.plusSeconds(30);
    applySanction(guest, createSanctionAdmin(), GuestSanctionType.SHARED_ROOM_RESTRICTION, expiresAt);
    assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();

    // DB 만료 시각보다 1ns 이른 요청도 제한 상태로 처리돼야 한다.
    roomTestClock.set(expiresAt.minusNanos(1));
    assertSharedRoomJoinDenied(tab);
    JsonFrames deniedRoomEvents = subscribeToRoom(tab.session, roomId);
    assertThat(roomSubscriptionCount(roomId)).isZero();
    assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();

    roomTestClock.set(expiresAt);
    tab.requestJoin();
    assertThat(tab.nextResult().path("code").asInt()).isEqualTo(200);
    RoomParticipant replacement = roomManager.findParticipation(guest.guestId()).orElseThrow();
    assertThat(replacement.roomId()).isEqualTo(roomId);
    assertThat(replacement.participationId()).isNotEqualTo(original.participationId());

    JsonFrames roomEvents = subscribeToRoom(tab.session, roomId);
    assertThat(roomSubscriptionCount(roomId)).isOne();
    publishRoomProbe(roomId, 1);
    assertThat(roomEvents.next("만료 시각에 재입장한 탭의 방 통지").path("sequence").asInt()).isEqualTo(1);
    assertThat(deniedRoomEvents.messages.poll(300, MILLISECONDS)).isNull();
  }

  @Test
  void pausesAndSettlesFullServiceRestrictionAtCommitAndClosesBothTabs() throws Exception {
    StompSession viewer = joinRoom(signUp("전체제한관찰")).session;
    GuestSession guest = signUp("전체제한대상");
    StompSession firstTab = joinRoom(guest).session;
    StompSession secondTab = openSession(guest);
    awaitConnectedTabs(guest, 2);
    RoomParticipant seat = roomManager.findParticipation(guest.guestId()).orElseThrow();
    long roomId = seat.roomId();
    BlockingQueue<SessionDisconnectEvent> closures = observeHandledDisconnects(guest);
    BlockingQueue<Runnable> endCallbacks = new LinkedBlockingQueue<>();
    ScheduledFuture<?> reservation = holdInitialFocusEnd(endCallbacks);
    TimerState running = startFocus(guest);
    Runnable oldEnd = endCallbacks.poll();
    assertThat(oldEnd).isNotNull();
    JsonFrames viewerEvents = subscribeToRoom(viewer, roomId);
    subscribeToRoom(firstTab, roomId);
    subscribeToRoom(secondTab, roomId);

    Instant appliedAt = NOW.plusSeconds(15);
    Instant committedAt = NOW.plusSeconds(45);
    Instant expiresAt = NOW.plus(Duration.ofHours(1));
    roomTestClock.set(appliedAt);
    TimerState alreadySettled = focusSettlementService.settle(guest.guestId(), appliedAt).orElseThrow();
    OperatorAccount admin = createSanctionAdmin();
    TransactionTemplate transaction = new TransactionTemplate(transactionManager);
    Runnable assertBeforeCommit = () -> {
      assertThat(timerStore.find(guest.guestId())).contains(alreadySettled);
      assertThat(visitStore.findVisitByGuestId(guest.guestId())).isEqualTo(15_000L);
      assertThat(roomManager.findParticipation(guest.guestId())).contains(seat);
      assertThat(roomSubscriptionCount(roomId)).isEqualTo(3);
      verify(reservation, never()).cancel(false);
    };

    transaction.executeWithoutResult(status -> {
      applySanction(guest, admin, GuestSanctionType.FULL_SERVICE_RESTRICTION, expiresAt);
      assertBeforeCommit.run();
      status.setRollbackOnly();
    });
    assertBeforeCommit.run();
    assertThat(getData(TIMER_URL, guest).path("status").asString()).isEqualTo("RUNNING");

    transaction.executeWithoutResult(status -> {
      var applied = applySanction(guest, admin, GuestSanctionType.FULL_SERVICE_RESTRICTION, expiresAt);
      assertThat(applied.appliedAt()).isEqualTo(appliedAt);
      assertBeforeCommit.run();
      // 제재 저장 시각과 실제 커밋 확인 시각을 다르게 두어 정산 경계를 검증한다.
      roomTestClock.set(committedAt);
    });

    TimerState paused = timerStore.find(guest.guestId()).orElseThrow();
    DailyFocusId focusId = new DailyFocusId(guest.guestId(), SEOUL_TODAY);
    assertThat(paused.status()).isEqualTo(TimerState.Status.PAUSED);
    assertThat(paused.intervalId()).isEqualTo(running.intervalId());
    assertThat(paused.pausedRemainingMs()).isEqualTo(Duration.between(committedAt, running.endsAt()).toMillis());
    assertThat(visitStore.findVisitByGuestId(guest.guestId())).isEqualTo(45_000L);
    assertThat(visitStore.findDailyFocusByKey(focusId)).isEqualTo(45_000L);
    verify(reservation).cancel(false);

    await("전체 제한 커밋 후 두 탭 종료").atMost(5, SECONDS).untilAsserted(() -> {
      assertThat(firstTab.isConnected()).isFalse();
      assertThat(secondTab.isConnected()).isFalse();
      assertThat(closures.stream().map(SessionDisconnectEvent::getSessionId).distinct().toList()).hasSize(2);
    });
    assertThat(closures).allSatisfy(event ->
        assertThat(event.getCloseStatus().getCode()).isEqualTo(CloseStatus.POLICY_VIOLATION.getCode()));
    assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();
    assertThat(roomSubscriptionCount(roomId)).isOne();
    JsonNode left = viewerEvents.next("전체 제한 커밋 후 방 퇴장 통지");
    assertThat(left.path("type").asString()).isEqualTo("ROOM_MEMBER_LEFT");
    assertThat(left.path("data").path("participationId").asString()).isEqualTo(seat.participationId().toString());

    for (String path : List.of(TIMER_URL, TODOS_URL, FOCUS_SUMMARY_URL, roomStateUrl(roomId))) {
      assertFullServiceRestricted(send("GET", path, null, guest), expiresAt);
    }
    assertFullServiceRestricted(send("POST", TIMER_URL + "/actions", """
        {"action":"RESUME","intervalId":"%s"}
        """.formatted(running.intervalId()), guest), expiresAt);
    HttpResponse<String> revisit = send("POST", "/api/v1/guests/me", null, guest);
    assertFullServiceRestricted(revisit, expiresAt);
    assertThat(revisit.headers().firstValue(HttpHeaders.SET_COOKIE)).isEmpty();
    assertFullServiceStompHandshakeDenied(guest);

    // 취소 전에 실행 큐에 들어간 예약과 다음 정산이 뒤늦게 도착해도 누적이 늘지 않는다.
    Instant afterOldEnd = running.endsAt().plusMillis(1);
    roomTestClock.set(afterOldEnd);
    oldEnd.run();
    focusSettlementService.settle(guest.guestId(), afterOldEnd);
    assertThat(timerStore.find(guest.guestId())).contains(paused);
    assertThat(visitStore.findVisitByGuestId(guest.guestId())).isEqualTo(45_000L);
    assertThat(visitStore.findDailyFocusByKey(focusId)).isEqualTo(45_000L);
    verify(reservation, times(1)).cancel(false);
  }

  @Test
  void allowsOwnInquiryAndSelfDeletionDuringFullServiceRestriction() throws Exception {
    GuestSession guest = signUp("전체제한문의");
    GuestSession other = signUp("전체제한문의타인");
    OperatorAccount admin = createSanctionAdmin();
    var sanction = applySanction(guest, admin, GuestSanctionType.FULL_SERVICE_RESTRICTION, null);
    assertFullServiceRestricted(send("GET", TIMER_URL, null, guest), null);

    long inquiryId = submitInquiry(guest);
    long otherInquiryId = submitInquiry(other);
    String answer = "공동 카페 이용 제한을 확인했습니다.";
    assertThat(jdbcTemplate.update("""
        update inquiry
        set status = 'ANSWERED', public_answer = ?, assignee_operator_id = ?, assigned_at = ?, answered_at = ?
        where id = ?
        """, answer, admin.getOperatorId(), NOW.atOffset(ZoneOffset.UTC), NOW.atOffset(ZoneOffset.UTC), inquiryId))
        .isOne();
    JsonNode list = getData(INQUIRIES_URL, guest).path("inquiries");
    assertThat(list.size()).isOne();
    assertThat(list.path(0).path("inquiryId").asLong()).isEqualTo(inquiryId);
    JsonNode detail = getData(INQUIRIES_URL + "/" + inquiryId, guest);
    assertThat(detail.path("status").asString()).isEqualTo("ANSWERED");
    assertThat(detail.path("publicAnswer").asString()).isEqualTo(answer);
    assertThat(detail.path("answeredAt").asString()).isEqualTo(NOW.toString());
    assertThat(send("GET", INQUIRIES_URL + "/" + otherInquiryId, null, guest).statusCode()).isEqualTo(404);
    assertThat(send("GET", INQUIRIES_URL + "/" + inquiryId, null, null).statusCode()).isEqualTo(401);

    // Hibernate가 만든 H2 제약에 V2·V22·V25의 삭제 규칙을 적용해 실제 삭제 요청을 실행한다.
    setH2GuestDeleteRule("guest_setting", "CASCADE");
    setH2GuestDeleteRule("inquiry", "SET NULL");
    setH2GuestDeleteRule("guest_sanction", "SET NULL");
    assertThat(send("DELETE", "/api/v1/guests/me", null, null).statusCode()).isEqualTo(401);
    HttpResponse<String> deletion = send("DELETE", "/api/v1/guests/me", null, guest);
    assertNoContent(deletion);
    HttpCookie expiredCookie = HttpCookie.parse(deletion.headers().firstValue(HttpHeaders.SET_COOKIE)
        .orElseThrow()).getFirst();
    assertThat(expiredCookie.getName()).isEqualTo("guestId");
    assertThat(expiredCookie.getValue()).isEmpty();
    assertThat(expiredCookie.getMaxAge()).isZero();
    assertThat(jdbcTemplate.queryForList("select guest_id from guest where guest_id in (?, ?)", Long.class,
        guest.guestId(), other.guestId())).containsExactly(other.guestId());
    assertThat(jdbcTemplate.queryForObject("select guest_id from inquiry where id = ?", Long.class, inquiryId))
        .isNull();
    assertThat(jdbcTemplate.queryForObject("select guest_id from guest_sanction where id = ?", Long.class,
        sanction.sanctionId())).isNull();
    assertThat(send("GET", INQUIRIES_URL + "/" + inquiryId, null, guest).statusCode()).isEqualTo(401);
  }

  @Test
  void resumesManuallyAtFullServiceRestrictionExpiryWhileSharedRoomRestrictionRemains() throws Exception {
    GuestSession guest = signUp("전체제한만료");
    RoomConnection tab = joinRoom(guest);
    holdInitialFocusEnd(new LinkedBlockingQueue<>());
    TimerState running = startFocus(guest);
    OperatorAccount admin = createSanctionAdmin();
    applySanction(guest, admin, GuestSanctionType.SHARED_ROOM_RESTRICTION, null);

    Instant committedAt = NOW.plusSeconds(45);
    // 일반 단절 보관 기한보다 오래 제한해도 제재로 일시정지한 구간은 보존돼야 한다.
    Instant expiresAt = committedAt.plus(Duration.ofHours(25));
    roomTestClock.set(committedAt);
    applySanction(guest, admin, GuestSanctionType.FULL_SERVICE_RESTRICTION, expiresAt);
    await("전체 제한 후 기존 탭 종료").atMost(5, SECONDS).until(() -> !tab.session.isConnected());

    roomTestClock.set(expiresAt.minusNanos(1));
    assertFullServiceRestricted(send("GET", TIMER_URL, null, guest), expiresAt);
    roomTestClock.set(expiresAt);
    RoomConnection reconnected = connect(guest);
    JsonNode timer = getData(TIMER_URL, guest);
    long remainingMs = Duration.between(committedAt, running.endsAt()).toMillis();
    assertThat(timer.path("status").asString()).isEqualTo("PAUSED");
    assertThat(timer.path("intervalId").asString()).isEqualTo(running.intervalId().toString());
    assertThat(timer.path("remainingMs").asLong()).isEqualTo(remainingMs);
    assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, guest));
    assertSharedRoomJoinDenied(reconnected);
    assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();

    HttpResponse<String> resume = send("POST", TIMER_URL + "/actions", """
        {"action":"RESUME","intervalId":"%s"}
        """.formatted(running.intervalId()), guest);
    assertThat(resume.statusCode()).isEqualTo(200);
    TimerState resumed = timerStore.find(guest.guestId()).orElseThrow();
    assertThat(resumed.status()).isEqualTo(TimerState.Status.RUNNING);
    assertThat(resumed.intervalId()).isEqualTo(running.intervalId());
    assertThat(resumed.runningSince()).isEqualTo(expiresAt);
    assertThat(resumed.endsAt()).isEqualTo(expiresAt.plusMillis(remainingMs));
    assertThat(getData(TODOS_URL, guest).path("todos").isArray()).isTrue();
    awaitSubscriptionProbe(reconnected.session);
    assertSharedRoomJoinDenied(reconnected);
  }

  @Test
  void publishesRoomJoinAndLeaveOncePerSubscribedTab() throws Exception {
    GuestSession observer = signUp("입퇴장관찰자");
    GuestSession visitor = signUp("입퇴장참여자");
    GuestSession outsider = signUp("입퇴장다른방");
    RoomConnection firstTab = connect(observer);
    firstTab.requestJoin();
    assertThat(firstTab.nextResult().path("code").asInt()).isEqualTo(200);
    long roomId = roomManager.findParticipation(observer.guestId()).orElseThrow().roomId();
    JsonFrames firstEvents = subscribeToRoom(firstTab.session, roomId);
    StompSession secondTab = openSession(observer);
    JsonFrames secondEvents = subscribeToRoom(secondTab, roomId);

    // 다른 방 탭도 실제로 구독을 유지하게 해 방별 전달 범위를 확인한다.
    Room otherRoom = roomManager.generateRoom();
    roomManager.addParticipation(new RoomParticipant(
        UUID.randomUUID(), outsider.guestId(), otherRoom.getRoomId(), 0, NOW));
    StompSession outsideTab = openSession(outsider);
    JsonFrames outsideEvents = subscribeToRoom(outsideTab, otherRoom.getRoomId());

    RoomConnection visitorTab = connect(visitor);
    visitorTab.requestJoin();
    JsonNode assignmentResult = visitorTab.nextResult();
    assertThat(assignmentResult.path("code").asInt()).isEqualTo(200);
    RoomParticipant assigned = roomManager.findParticipation(visitor.guestId()).orElseThrow();
    assertThat(assigned.roomId()).isEqualTo(roomId);
    assertAssignment(assignmentResult.path("data").path("participants")
        .path(Long.toString(visitor.guestId())), assigned);

    JsonNode joined = firstEvents.next("첫 탭 입장 통지");
    assertThat(joined.path("type").asString()).isEqualTo("ROOM_MEMBER_JOINED");
    assertThat(joined.path("roomId").asLong()).isEqualTo(roomId);
    assertThat(joined.path("data").path("guestId").asLong()).isEqualTo(visitor.guestId());
    assertThat(joined.path("data").path("seatIndex").asInt()).isEqualTo(assigned.seatIndex());
    assertThat(joined.path("data").path("participationId").asString())
        .isEqualTo(assigned.participationId().toString());
    assertThat(secondEvents.next("두 번째 탭 입장 통지")).isEqualTo(joined);

    // 기존 배정을 반환한 뒤에는 두 관찰 탭 모두 다음 실제 변경인 퇴장 통지를 받아야 한다.
    visitorTab.requestJoin();
    assertThat(visitorTab.nextResult()).isEqualTo(assignmentResult);
    JsonFrames visitorEvents = subscribeToRoom(visitorTab.session, roomId);
    assertNoContent(send("DELETE", ROOM_MEMBERSHIP_URL, null, visitor));

    JsonNode left = firstEvents.next("첫 탭 퇴장 통지");
    assertThat(left.path("type").asString()).isEqualTo("ROOM_MEMBER_LEFT");
    assertThat(left.path("roomId").asLong()).isEqualTo(roomId);
    assertThat(left.path("data").path("participationId").asString())
        .isEqualTo(assigned.participationId().toString());
    assertThat(secondEvents.next("두 번째 탭 퇴장 통지")).isEqualTo(left);

    assertNoContent(send("DELETE", ROOM_MEMBERSHIP_URL, null, visitor));
    assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, visitor));

    // 개인 응답이 도착한 뒤 각 방 구독에 추가 통지가 남았는지 확인한다.
    for (StompSession session : List.of(firstTab.session, secondTab, outsideTab, visitorTab.session)) {
      awaitSubscriptionProbe(session);
    }
    assertThat(visitorTab.session.isConnected()).isTrue();
    assertThat(outsideTab.isConnected()).isTrue();
    assertThat(firstEvents.messages).as("첫 탭 추가 입·퇴장 통지").isEmpty();
    assertThat(secondEvents.messages).as("두 번째 탭 추가 입·퇴장 통지").isEmpty();
    assertThat(outsideEvents.messages).as("다른 방 입·퇴장 통지").isEmpty();
    assertThat(visitorEvents.messages).as("퇴장한 탭의 기존 방 구독").isEmpty();
  }

  @Test
  void publishesMembershipChangesOncePerTabAndOnlyToTheGuest() throws Exception {
    GuestSession guest = signUp("모드동기화");
    GuestSession other = signUp("모드관찰자");

    // 같은 방의 다른 게스트도 자신의 통지를 받을 수 있는 상태로 준비한다.
    RoomConnection otherTab = connect(other);
    JsonFrames otherMembership = otherTab.subscribeToMembership();
    otherTab.requestJoin();
    assertThat(otherTab.nextResult().path("code").asInt()).isEqualTo(200);
    JsonNode otherShared = nextMembership(otherMembership);
    assertThat(otherShared.path("mode").asString()).isEqualTo("SHARED");

    RoomConnection firstTab = connect(guest);
    JsonFrames firstMembership = firstTab.subscribeToMembership();
    RoomConnection secondTab = connect(guest);
    JsonFrames secondMembership = secondTab.subscribeToMembership();

    firstTab.requestJoin();
    assertThat(firstTab.nextResult().path("code").asInt()).isEqualTo(200);
    JsonNode shared = nextMembership(firstMembership);
    assertThat(shared.path("mode").asString()).isEqualTo("SHARED");
    assertThat(shared.path("assignment").path("roomId"))
        .isEqualTo(otherShared.path("assignment").path("roomId"));
    assertThat(shared).isEqualTo(getData(ROOM_MEMBERSHIP_URL, guest));
    assertThat(nextMembership(secondMembership)).isEqualTo(shared);

    assertNoContent(send("DELETE", ROOM_MEMBERSHIP_URL, null, guest));
    JsonNode solo = nextMembership(firstMembership);
    assertSoloMembership(solo);
    assertThat(nextMembership(secondMembership)).isEqualTo(solo);

    assertThat(firstMembership.messages.poll(300, MILLISECONDS)).as("첫 탭 추가 통지").isNull();
    assertThat(secondMembership.messages.poll(300, MILLISECONDS)).as("두 번째 탭 추가 통지").isNull();
    assertThat(otherMembership.messages.poll(300, MILLISECONDS)).as("다른 게스트 통지").isNull();
  }

  private JsonNode nextMembership(JsonFrames frames) throws InterruptedException {
    JsonNode event = frames.next("방 참여 상태 STOMP 통지");
    assertThat(event.path("type").asString()).isEqualTo("ROOM_MEMBERSHIP_CHANGED");
    return event.path("data");
  }

  private JsonFrames subscribeToRoom(StompSession session, long roomId) throws InterruptedException {
    JsonFrames frames = new JsonFrames();
    session.subscribe(roomTopic(roomId), frames);
    awaitSubscriptionProbe(session);
    return frames;
  }

  private OperatorAccount createSanctionAdmin() {
    return operatorAccounts.save(OperatorAccount.createInitialAdmin("room-sanction-" + UUID.randomUUID(), "unused"));
  }

  private AdminGuestSanctionResponse applySanction(GuestSession guest, OperatorAccount admin,
      GuestSanctionType type, Instant expiresAt) {
    return sanctionService.apply(guest.guestId(), admin.getOperatorId(), admin.getRole(), admin.getSessionVersion(),
        new AdminGuestSanctionRequest(type, "공동 카페 운영 조치", expiresAt, null));
  }

  private void assertSharedRoomJoinDenied(RoomConnection tab) throws InterruptedException {
    tab.requestJoin();
    JsonNode denied = tab.nextResult();
    assertThat(denied.path("code").asInt()).isEqualTo(403);
    assertThat(denied.path("message").asString()).isEqualTo(ErrorCode.SHARED_ROOM_RESTRICTED.getMessage());
  }

  private void assertFullServiceRestricted(HttpResponse<String> response, Instant expiresAt) {
    assertThat(response.statusCode()).as("%s %s", response.request().method(), response.uri()).isEqualTo(403);
    JsonNode notice = objectMapper.readTree(response.body()).path("data");
    assertThat(notice.path("reasonCode").asString()).isEqualTo(ErrorCode.FULL_SERVICE_RESTRICTED.name());
    if (expiresAt == null) {
      assertThat(notice.path("expiresAt").isNull()).isTrue();
    } else {
      assertThat(notice.path("expiresAt").asString()).isEqualTo(expiresAt.toString());
    }
  }

  private void assertFullServiceStompHandshakeDenied(GuestSession guest) {
    var rejected = http.newWebSocketBuilder().subprotocols("v12.stomp")
        .header(HttpHeaders.COOKIE, guest.cookie())
        .buildAsync(URI.create("ws://localhost:" + port + "/ws-stomp"), new WebSocket.Listener() {})
        .thenAccept(WebSocket::abort);
    assertThatThrownBy(() -> rejected.get(5, SECONDS))
        .hasCauseInstanceOf(WebSocketHandshakeException.class)
        .satisfies(error -> assertThat(
            ((WebSocketHandshakeException) error.getCause()).getResponse().statusCode()).isEqualTo(403));
  }

  private long submitInquiry(GuestSession guest) throws Exception {
    String boundary = "inquiry-" + UUID.randomUUID();
    String body = """
        --%s
        Content-Disposition: form-data; name="title"

        Service access
        --%s
        Content-Disposition: form-data; name="body"

        Please check my restriction.
        --%s--
        """.formatted(boundary, boundary, boundary).replace("\n", "\r\n");
    HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + INQUIRIES_URL))
        .timeout(Duration.ofSeconds(10))
        .header(HttpHeaders.COOKIE, guest.cookie())
        .header(HttpHeaders.CONTENT_TYPE, "multipart/form-data; boundary=" + boundary)
        .POST(HttpRequest.BodyPublishers.ofString(body))
        .build();
    HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).isEqualTo(201);
    JsonNode data = objectMapper.readTree(response.body()).path("data");
    assertThat(data.path("status").asString()).isEqualTo("RECEIVED");
    return data.path("inquiryId").asLong();
  }

  private void setH2GuestDeleteRule(String table, String rule) {
    String constraint = jdbcTemplate.queryForObject("""
        select t.constraint_name
        from information_schema.table_constraints t
        join information_schema.key_column_usage k
          on k.constraint_schema = t.constraint_schema and k.constraint_name = t.constraint_name
        where t.table_schema = current_schema and lower(t.table_name) = ? and lower(k.column_name) = 'guest_id'
          and t.constraint_type = 'FOREIGN KEY'
        """, String.class, table);
    jdbcTemplate.execute("alter table %s drop constraint \"%s\"".formatted(table, constraint));
    jdbcTemplate.execute("""
        alter table %s add constraint "%s" foreign key (guest_id) references guest(guest_id) on delete %s
        """.formatted(table, constraint, rule));
  }

  private int roomSubscriptionCount(long roomId) {
    var headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
    headers.setDestination(roomTopic(roomId));
    return simpleBroker.getSubscriptionRegistry()
        .findSubscriptions(MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders()))
        .values().stream().mapToInt(List::size).sum();
  }

  private Instant setNearSessionExpiration(GuestSession guest) {
    Instant expiresAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).plusSeconds(300);
    assertThat(jdbcTemplate.update("update guest_session set expires_at = ? where guest_id = ?",
        expiresAt.atOffset(ZoneOffset.UTC), guest.guestId())).isEqualTo(1);
    return expiresAt;
  }

  private ChannelInterceptor inboundRejectionProbe(SimpMessageType type, String destination,
      CompletableFuture<AccessDeniedException> denied) {
    return new ChannelInterceptor() {
      @Override
      public void afterSendCompletion(Message<?> message, MessageChannel channel, boolean sent,
          Exception exception) {
        var headers = message.getHeaders();
        if (!sent && exception instanceof AccessDeniedException rejection
            && SimpMessageHeaderAccessor.getMessageType(headers) == type
            && destination.equals(SimpMessageHeaderAccessor.getDestination(headers))) {
          denied.complete(rejection);
        }
      }
    };
  }

  private RoomUpdateSubscriptions subscribeToRoomUpdates(GuestSession owner, GuestSession viewer,
      GuestSession outsider) throws Exception {
    joinRoom(viewer);
    joinRoom(owner);
    RoomParticipant participant = roomManager.findParticipation(owner.guestId()).orElseThrow();
    StompSession sameRoomTab = openSession(viewer);
    JsonFrames sameRoomEvents = subscribeToRoom(sameRoomTab, participant.roomId());

    Room otherRoom = roomManager.generateRoom();
    roomManager.addParticipation(new RoomParticipant(
        UUID.randomUUID(), outsider.guestId(), otherRoom.getRoomId(), 0, NOW));
    StompSession otherRoomTab = openSession(outsider);
    JsonFrames otherRoomEvents = subscribeToRoom(otherRoomTab, otherRoom.getRoomId());
    return new RoomUpdateSubscriptions(participant, sameRoomTab, sameRoomEvents,
        otherRoomTab, otherRoomEvents);
  }

  private String roomTopic(long roomId) {
    return "/topic/rooms/" + roomId;
  }

  private void publishRoomProbe(long roomId, int sequence) {
    messagingTemplate.convertAndSend(roomTopic(roomId), objectMapper.writeValueAsBytes(
        Map.of("sequence", sequence)));
  }

  private void awaitSubscriptionProbe(StompSession session) throws InterruptedException {
    // 같은 세션으로 테스트 응답을 받아 앞선 구독이 처리됐고 연결이 살아 있는지 확인한다.
    JsonFrames probe = new JsonFrames();
    StompSession.Subscription timerSubscription = session.subscribe("/user/queue/timer", probe);
    try {
      session.send("/app/timer/test", new byte[0]);
      assertThat(probe.next("STOMP 연결 확인").path("type").asString()).isEqualTo("TIMER_TEST");
    } finally {
      timerSubscription.unsubscribe();
    }
  }

  private RoomConnection joinRoom(GuestSession guest) throws Exception {
    RoomConnection connection = connect(guest);
    connection.requestJoin();
    assertThat(connection.nextResult().path("code").asInt()).isEqualTo(200);
    return connection;
  }

  private void requestJoinsConcurrently(List<RoomConnection> connections,
      LongPredicate matchesGuest) throws InterruptedException {
    // 모든 입장 요청이 서버에 도착한 뒤 실제 배정 로직을 실행한다.
    CountDownLatch requestsArrived = new CountDownLatch(connections.size());
    CountDownLatch startAssignment = new CountDownLatch(1);
    doAnswer(invocation -> {
      requestsArrived.countDown();
      assertThat(startAssignment.await(5, SECONDS)).isTrue();
      return invocation.callRealMethod();
    }).when(roomService).joinRoom(longThat(matchesGuest::test));

    // 실제 수신 채널의 풀을 테스트 동안만 확장해 모든 입장 요청이 동시에 대기하게 한다.
    var executor = inboundChannel.getExecutor();
    ThreadPoolExecutor pool = executor instanceof ThreadPoolTaskScheduler scheduler
        ? scheduler.getScheduledThreadPoolExecutor()
        : ((ThreadPoolTaskExecutor) executor).getThreadPoolExecutor();
    int originalPoolSize = pool.getCorePoolSize();
    pool.setCorePoolSize(Math.max(originalPoolSize, connections.size()));
    try {
      connections.forEach(RoomConnection::requestJoin);
      assertThat(requestsArrived.await(5, SECONDS)).as("동시에 대기 중인 입장 요청").isTrue();
    } finally {
      startAssignment.countDown();
      pool.setCorePoolSize(originalPoolSize);
    }
  }

  private void assertAssignment(JsonNode assignment, RoomParticipant participant) {
    assertThat(assignment.path("roomId").asLong()).isEqualTo(participant.roomId());
    assertThat(assignment.path("seatIndex").asInt()).isEqualTo(participant.seatIndex());
    assertThat(assignment.path("participationId").asString())
        .isEqualTo(participant.participationId().toString());
  }

  private void assertRoomVisit(GuestSession guest, RoomParticipant seat, Instant startedAt, long focusMs)
      throws Exception {
    JsonNode membership = getData(ROOM_MEMBERSHIP_URL, guest);
    assertThat(membership.path("mode").asString()).isEqualTo("SHARED");
    assertAssignment(membership.path("assignment"), seat);

    JsonNode state = getData(roomStateUrl(seat.roomId()), guest);
    JsonNode participant = findPublicParticipant(state, guest.guestId());
    assertThat(participant.path("visitStartedAt").asString()).isEqualTo(startedAt.toString());
    assertThat(participant.path("visitFocusMs").asLong()).isEqualTo(focusMs);
  }

  private void assertInternalError(JsonNode response) {
    assertThat(response.path("code").asInt()).isEqualTo(500);
    assertThat(response.path("message").asString())
        .isEqualTo(ErrorCode.INTERNAL_SERVER_ERROR.getMessage());
    assertThat(response.path("data").isNull()).isTrue();
  }

  private void assertSoloMembership(JsonNode membership) {
    assertThat(membership.path("mode").asString()).isEqualTo("SOLO");
    assertThat(membership.path("assignment").isNull()).isTrue();
  }

  private long createAndSelectTodo(GuestSession guest) throws Exception {
    return createAndSelectTodo(guest, "집중할 일");
  }

  private long createAndSelectTodo(GuestSession guest, String title) throws Exception {
    String requestBody = objectMapper.writeValueAsString(Map.of(
        "title", title, "createRequestId", UUID.randomUUID()));
    HttpResponse<String> created = send("POST", TODOS_URL, requestBody, guest);
    assertThat(created.statusCode()).isEqualTo(201);
    long todoId = objectMapper.readTree(created.body()).path("data").path("todoId").asLong();
    selectCurrentTodo(guest, todoId);
    return todoId;
  }

  private void selectCurrentTodo(GuestSession guest, long todoId) throws Exception {
    assertNoContent(send("PUT", TODOS_URL + "/current", """
        {"todoId":%d}
        """.formatted(todoId), guest));
  }

  private BlockingQueue<SessionDisconnectEvent> observeHandledDisconnects(GuestSession guest) {
    return disconnectProbe.observe(Long.toString(guest.guestId()));
  }

  private ApplicationListener<ApplicationEvent> observeLastDisconnects(GuestSession guest,
      BlockingQueue<LastGuestSessionDisconnected> disconnects) {
    ApplicationListener<ApplicationEvent> listener = event -> {
      if (event instanceof PayloadApplicationEvent<?> payload
          && payload.getPayload() instanceof LastGuestSessionDisconnected disconnected
          && disconnected.guestId() == guest.guestId()) {
        disconnects.add(disconnected);
      }
    };
    applicationContext.addApplicationListener(listener);
    return listener;
  }

  private ChannelInterceptor observeHeartbeats(GuestSession guest, BlockingQueue<HeartbeatDelivery> deliveries) {
    String guestName = Long.toString(guest.guestId());
    ChannelInterceptor probe = new ChannelInterceptor() {
      @Override
      public void afterSendCompletion(Message<?> message, MessageChannel channel, boolean sent,
          Exception exception) {
        var headers = message.getHeaders();
        var user = SimpMessageHeaderAccessor.getUser(headers);
        if (SimpMessageHeaderAccessor.getMessageType(headers) == SimpMessageType.HEARTBEAT
            && user != null && guestName.equals(user.getName())) {
          deliveries.add(new HeartbeatDelivery(sent, exception));
        }
      }
    };
    inboundChannel.addInterceptor(0, probe);
    return probe;
  }

  private ScheduledFuture<?> holdInitialFocusEnd(BlockingQueue<Runnable> endCallbacks) {
    ScheduledFuture<?> reservation = mock(ScheduledFuture.class);
    doAnswer(invocation -> {
      endCallbacks.add(invocation.getArgument(0, Runnable.class));
      return reservation;
    }).when(timerTaskScheduler).schedule(any(Runnable.class), eq(NOW.plus(Duration.ofMinutes(25))));
    return reservation;
  }

  private TimerState startFocus(GuestSession guest) throws Exception {
    focusIdsWithFixtures.add(new DailyFocusId(guest.guestId(), SEOUL_TODAY));
    assertThat(send("POST", TIMER_URL + "/actions", """
        {"action":"START"}
        """, guest).statusCode()).isEqualTo(200);
    return timerStore.find(guest.guestId()).orElseThrow();
  }

  private DisconnectedTimer disconnectRunningTimer(GuestSession guest) throws Exception {
    RoomConnection tab = joinRoom(guest);
    BlockingQueue<SessionDisconnectEvent> closures = observeHandledDisconnects(guest);
    holdInitialFocusEnd(new LinkedBlockingQueue<>());
    TimerState running = startFocus(guest);

    Instant disconnectedAt = NOW.plusSeconds(45);
    roomTestClock.set(disconnectedAt);
    tab.session.disconnect();
    assertThat(closures.poll(5, SECONDS)).as("타이머 보관 시작").isNotNull();
    TimerState paused = timerStore.find(guest.guestId()).orElseThrow();
    assertThat(paused.status()).isEqualTo(TimerState.Status.PAUSED);
    assertThat(paused.intervalId()).isEqualTo(running.intervalId());
    assertThat(paused.pausedRemainingMs()).isEqualTo(Duration.between(disconnectedAt, running.endsAt()).toMillis());
    return new DisconnectedTimer(disconnectedAt, paused);
  }

  private void assertFocusTotals(GuestSession guest, long expectedMs) throws Exception {
    JsonNode summary = getData(FOCUS_SUMMARY_URL, guest);
    assertThat(summary.path("todayFocusMs").asLong()).isEqualTo(expectedMs);
    assertThat(summary.path("visitFocusMs").asLong()).isEqualTo(expectedMs);
  }

  private TimerState prepareRunningFocus(long guestId) {
    return prepareRunningFocus(guestId, NOW);
  }

  private TimerState prepareRunningFocus(long guestId, Instant settleAt) {
    focusIdsWithFixtures.add(new DailyFocusId(guestId, SEOUL_TODAY));
    jdbcTemplate.update("""
        insert into daily_focus
          (guest_id, focus_date, total_focus_ms, created_at, last_modified_at)
        values (?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
        """, guestId, SEOUL_TODAY, 120_000L);
    TimerDurations durations = new TimerDurations(1500, 300, 900);
    long durationMs = durations.durationMs(TimerState.Phase.FOCUS);
    Instant startedAt = NOW.minusSeconds(45);
    TimerState running = new TimerState(UUID.randomUUID(), TimerState.Phase.FOCUS,
        TimerState.Status.RUNNING, durationMs, startedAt, startedAt.plusMillis(durationMs),
        null, durations, 0);
    timerStore.update(guestId, current -> running);
    return focusSettlementService.settle(guestId, settleAt).orElseThrow();
  }

  private StudyState prepareStudyState(GuestSession guest) throws Exception {
    long todoId = createAndSelectTodo(guest);
    TimerState running = prepareRunningFocus(guest.guestId());
    StudyState study = readStudyState(guest);
    JsonNode timer = study.timer();
    assertThat(timer.path("status").asString()).isEqualTo("RUNNING");
    assertThat(timer.path("intervalId").asString()).isEqualTo(running.intervalId().toString());
    assertThat(timer.path("endsAt").asString()).isEqualTo(running.endsAt().toString());
    assertThat(timer.path("serverNow").asString()).isEqualTo(NOW.toString());
    assertThat(Duration.between(
        Instant.parse(timer.path("serverNow").asString()),
        Instant.parse(timer.path("endsAt").asString())))
        .isEqualTo(Duration.ofMinutes(25).minusSeconds(45));
    assertThat(study.currentTodo().path("todoId").asLong()).isEqualTo(todoId);
    assertThat(study.focusSummary().path("todayFocusMs").asLong()).isEqualTo(165_000L);
    assertThat(study.focusSummary().path("visitFocusMs").asLong()).isEqualTo(45_000L);
    assertThat(study.storedTimer()).isEqualTo(running);
    assertThat(study.persistedFocusMs()).isEqualTo(120_000L);
    return study;
  }

  private StudyState readStudyState(GuestSession guest) throws Exception {
    long persistedFocusMs = jdbcTemplate.queryForObject("""
        select total_focus_ms from daily_focus where guest_id = ? and focus_date = ?
        """, Long.class, guest.guestId(), SEOUL_TODAY);
    return new StudyState(getData(TIMER_URL, guest),
        getData(TODOS_URL, guest).path("currentTodo"), getData(FOCUS_SUMMARY_URL, guest),
        timerStore.find(guest.guestId()).orElseThrow(), persistedFocusMs);
  }

  private JsonNode getData(String path, GuestSession guest) throws Exception {
    HttpResponse<String> response = send("GET", path, null, guest);
    assertThat(response.statusCode()).isEqualTo(200);
    return objectMapper.readTree(response.body()).path("data");
  }

  private String roomStateUrl(long roomId) {
    return "/api/v1/rooms/" + roomId + "/state";
  }

  private void assertRoomStateError(long roomId, GuestSession guest, ErrorCode errorCode)
      throws Exception {
    HttpResponse<String> response = send("GET", roomStateUrl(roomId), null, guest);
    assertThat(response.statusCode()).isEqualTo(errorCode.getHttpStatus().value());
    JsonNode error = objectMapper.readTree(response.body());
    assertThat(error.path("message").asString()).isEqualTo(errorCode.getMessage());
    assertThat(error.path("data").isNull()).isTrue();
  }

  private JsonNode getPublicTaskTitle(long roomId, GuestSession viewer, GuestSession owner)
      throws Exception {
    JsonNode state = getData(roomStateUrl(roomId), viewer);
    return findPublicParticipant(state, owner.guestId()).path("currentTaskTitle");
  }

  private void setTaskSharing(GuestSession owner, boolean share) throws Exception {
    HttpResponse<String> response = send("PATCH", DISPLAY_SETTINGS_URL,
        """
        {"shareCurrentTask":%s}
        """.formatted(share), owner);
    assertThat(response.statusCode()).isEqualTo(200);
    JsonNode saved = objectMapper.readTree(response.body()).path("data").path("shareCurrentTask");
    assertThat(saved.isBoolean()).isTrue();
    assertThat(saved.asBoolean()).isEqualTo(share);
  }

  private void assertTitleRemoval(JsonNode event, RoomParticipant participant) {
    assertThat(roomMemberUpdateData(event, participant).path("currentTaskTitle").isNull()).isTrue();
  }

  private void assertTaskSharingUpdate(JsonNode event, RoomParticipant participant,
      boolean shareCurrentTask, boolean shareTodayTasks) {
    JsonNode data = roomMemberUpdateData(event, participant);
    assertThat(data.path("shareCurrentTask").isBoolean()).isTrue();
    assertThat(data.path("shareCurrentTask").asBoolean()).isEqualTo(shareCurrentTask);
    assertThat(data.path("shareTodayTasks").isBoolean()).isTrue();
    assertThat(data.path("shareTodayTasks").asBoolean()).isEqualTo(shareTodayTasks);
    assertThat(data.has("currentTaskTitle")).isFalse();
    assertThat(data.has("todayTasks")).isFalse();
  }

  private JsonNode roomMemberUpdateData(JsonNode event, RoomParticipant participant) {
    assertThat(event.path("type").asString()).isEqualTo("ROOM_MEMBER_UPDATED");
    assertThat(event.path("roomId").asLong()).isEqualTo(participant.roomId());
    JsonNode data = event.path("data");
    assertThat(data.path("participationId").asString())
        .isEqualTo(participant.participationId().toString());
    return data;
  }

  private <T> ChannelInterceptor observeCommittedRoomUpdate(long roomId, Supplier<T> readState,
      BlockingQueue<T> statesAtPublication) {
    TransactionTemplate committedRead = new TransactionTemplate(transactionManager);
    committedRead.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    committedRead.setReadOnly(true);

    return new ChannelInterceptor() {
      @Override
      public Message<?> preSend(Message<?> message, MessageChannel channel) {
        if (roomTopic(roomId).equals(SimpMessageHeaderAccessor.getDestination(message.getHeaders()))) {
          // 발행하는 순간 별도 트랜잭션으로 읽어 해당 변경이 이미 커밋됐는지 확인한다.
          statesAtPublication.add(committedRead.execute(status -> readState.get()));
        }
        return message;
      }
    };
  }

  private JsonNode findPublicParticipant(JsonNode roomState, long guestId) {
    for (JsonNode participant : roomState.path("participants")) {
      if (participant.path("guestId").asLong() == guestId) {
        return participant;
      }
    }
    throw new AssertionError("방 상태에 게스트가 없습니다. guestId=" + guestId);
  }

  private void assertNoContent(HttpResponse<String> response) {
    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(response.body()).isEmpty();
  }

  private void assertRoomMetrics(int activeRooms, int occupiedSeats) {
    assertThat(meterRegistry.get("rooms.active").gauge().value()).as("활성 방 수")
        .isEqualTo((double) activeRooms);
    assertThat(meterRegistry.get("rooms.seats.occupied").gauge().value()).as("점유 좌석 수")
        .isEqualTo((double) occupiedSeats);
  }

  private Room seedRoom(Set<Integer> freeSeats, GuestSession... connectedGuests) throws Exception {
    Room room = roomManager.generateRoom();
    int nextConnectedGuest = 0;
    for (int seatIndex = 0; seatIndex < room.getSettings().maxParticipants(); seatIndex++) {
      if (freeSeats.contains(seatIndex)) {
        continue;
      }
      long guestId;
      if (nextConnectedGuest < connectedGuests.length) {
        guestId = connectedGuests[nextConnectedGuest++].guestId();
      } else {
        guestId = nextOfflineGuestId++;
        guestIdsWithFixtures.add(guestId);
      }
      roomManager.addParticipation(new RoomParticipant(
          UUID.randomUUID(), guestId, room.getRoomId(), seatIndex, NOW));
    }

    for (GuestSession guest : connectedGuests) {
      connect(guest);
      awaitConnectedTabs(guest, 1);
    }
    return room;
  }

  private void awaitConnectedTabs(GuestSession guest, int count) {
    await("방 배정에 사용할 STOMP 연결").atMost(5, SECONDS).until(() -> {
      SimpUser user = userRegistry.getUser(Long.toString(guest.guestId()));
      return user != null && user.getSessions().size() == count;
    });
  }

  private List<Room> seedOccupiedRooms(long existingGuestId, int occupiedSeats) {
    List<Room> rooms = new ArrayList<>();
    for (int index = 0; index < occupiedSeats; index++) {
      int seatIndex = index % RoomSettings.DEFAULT_SEAT_COUNT;
      if (seatIndex == 0) {
        rooms.add(roomManager.generateRoom());
      }
      long guestId = index == 0 ? existingGuestId : 10_000L + index;
      if (index != 0) {
        guestIdsWithFixtures.add(guestId);
      }
      roomManager.addParticipation(new RoomParticipant(
          UUID.randomUUID(), guestId, rooms.getLast().getRoomId(), seatIndex, NOW));
    }
    return rooms;
  }

  private List<GuestSession> signUpGuests(String nicknamePrefix, int count) throws Exception {
    List<GuestSession> guests = new ArrayList<>();
    for (int index = 1; index <= count; index++) {
      guests.add(signUp(nicknamePrefix + index));
    }
    return guests;
  }

  private GuestSession signUp(String nickname) throws Exception {
    HttpResponse<String> response = send("POST", "/api/v1/guests/signup", """
        {"nickname":"%s"}
        """.formatted(nickname), null);
    assertThat(response.statusCode()).isEqualTo(204);
    String cookie = response.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
    Long guestId = jdbcTemplate.queryForObject(
        "select guest_id from guest where nickname = ?", Long.class, nickname);
    guestIdsWithFixtures.add(guestId);
    return new GuestSession(guestId, cookie);
  }

  private HttpResponse<String> send(String method, String path, String body, GuestSession guest)
      throws Exception {
    return http.send(request(method, path, body, guest), HttpResponse.BodyHandlers.ofString());
  }

  private HttpRequest request(String method, String path, String body, GuestSession guest) {
    var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .timeout(Duration.ofSeconds(10))
        .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(body));
    if (body != null) {
      request.header(HttpHeaders.CONTENT_TYPE, "application/json");
    }
    if (guest != null) {
      request.header(HttpHeaders.COOKIE, guest.cookie());
    }
    return request.build();
  }

  private RoomConnection connect(GuestSession guest) throws Exception {
    return new RoomConnection(openSession(guest));
  }

  private StompSession openSession(GuestSession guest) throws Exception {
    WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
    headers.add(HttpHeaders.COOKIE, guest.cookie());
    StompSession session = stomp.connectAsync("ws://localhost:" + port + "/ws-stomp", headers,
            new StompHeaders(), new StompSessionHandlerAdapter() {})
        .get(5, SECONDS);
    sessions.add(session);
    return session;
  }

  private WebSocketSession openHeartbeatTab(GuestSession guest) throws Exception {
    WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
    headers.add(HttpHeaders.COOKIE, guest.cookie());
    headers.setSecWebSocketProtocol("v12.stomp");
    CompletableFuture<String> connected = new CompletableFuture<>();
    WebSocketSession socket = new StandardWebSocketClient().execute(new TextWebSocketHandler() {
      @Override
      protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        if (message.getPayload().startsWith("CONNECTED")) {
          connected.complete(message.getPayload());
        }
      }
    }, headers, URI.create("ws://localhost:" + port + "/ws-stomp")).get(5, SECONDS);

    try {
      // 테스트에서 지정한 시각에만 실제 STOMP 하트비트 프레임을 보낸다.
      socket.sendMessage(new TextMessage("CONNECT\naccept-version:1.2\nhost:localhost\nheart-beat:20000,0\n\n\0"));
      assertThat(connected.get(5, SECONDS)).contains("heart-beat:20000,20000");
      return socket;
    } catch (Exception | AssertionError e) {
      socket.close();
      throw e;
    }
  }

  private record HeartbeatDelivery(boolean sent, Exception failure) {
  }

  private enum FirstAfterHeartbeatDeadline {
    END_TASK, SETTLEMENT, FOCUS_SUMMARY, ROOM_STATE
  }

  private record GuestSession(long guestId, String cookie) {
  }

  private record DisconnectedTimer(Instant disconnectedAt, TimerState paused) {
  }

  private record CommittedTaskState(boolean sharing, Long currentTodoId) {
  }

  private record RoomUpdateSubscriptions(RoomParticipant participant, StompSession sameRoomTab,
                                          JsonFrames sameRoomEvents, StompSession otherRoomTab,
                                          JsonFrames otherRoomEvents) {
  }

  private record StudyState(JsonNode timer, JsonNode currentTodo, JsonNode focusSummary,
                            TimerState storedTimer, long persistedFocusMs) {
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class FixedClockConfig {

    @Bean
    static HandledDisconnectProbe handledDisconnectProbe() {
      return new HandledDisconnectProbe();
    }

    @Bean
    @Primary
    RoomTestClock roomTestClock() {
      return new RoomTestClock(new AtomicReference<>(NOW), ZoneOffset.UTC);
    }
  }

  private static final class HandledDisconnectProbe implements BeanPostProcessor {

    private final Map<String, BlockingQueue<SessionDisconnectEvent>> observations = new ConcurrentHashMap<>();

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
      if (!(bean instanceof GuestStompSessionRegistry)) {
        return bean;
      }
      // STOMP 스레드가 실행 중인 레지스트리를 테스트마다 다시 스텁하지 않는다.
      var proxy = new ProxyFactory(bean);
      proxy.setProxyTargetClass(true);
      proxy.addAdvice((AfterReturningAdvice) (result, method, args, target) -> {
        if (args.length == 1 && args[0] instanceof SessionDisconnectEvent event && event.getUser() != null) {
          var events = observations.get(event.getUser().getName());
          if (events != null) {
            events.add(event);
          }
        }
      });
      return proxy.getProxy();
    }

    BlockingQueue<SessionDisconnectEvent> observe(String guestName) {
      return observations.computeIfAbsent(guestName, ignored -> new LinkedBlockingQueue<>());
    }

    void clear() {
      observations.clear();
    }
  }

  private static final class RoomTestClock extends Clock {

    private final AtomicReference<Instant> time;
    private final ZoneId zone;

    RoomTestClock(AtomicReference<Instant> time, ZoneId zone) {
      this.time = time;
      this.zone = zone;
    }

    void set(Instant instant) {
      time.set(instant);
    }

    @Override
    public Instant instant() {
      return time.get();
    }

    @Override
    public ZoneId getZone() {
      return zone;
    }

    @Override
    public Clock withZone(ZoneId newZone) {
      return new RoomTestClock(time, newZone);
    }
  }

  private final class RoomConnection {

    private final StompSession session;
    private final JsonFrames assignments = new JsonFrames();

    private RoomConnection(StompSession session) {
      this.session = session;
      session.subscribe(ASSIGNMENT_SUBSCRIPTION, assignments);
    }

    private void requestJoin() {
      session.send(JOIN_DESTINATION, new byte[0]);
    }

    private JsonNode nextResult() throws InterruptedException {
      return assignments.next("방 배정 STOMP 응답");
    }

    private JsonFrames subscribeToMembership() throws InterruptedException {
      JsonFrames membership = new JsonFrames();
      session.subscribe(MEMBERSHIP_SUBSCRIPTION, membership);
      awaitSubscriptionProbe(session);
      return membership;
    }
  }

  private final class JsonFrames implements StompFrameHandler {

    private final BlockingQueue<JsonNode> messages = new LinkedBlockingQueue<>();

    private JsonNode next(String description) throws InterruptedException {
      JsonNode message = messages.poll(5, SECONDS);
      assertThat(message).as(description).isNotNull();
      return message;
    }

    @Override
    public Type getPayloadType(StompHeaders headers) {
      return byte[].class;
    }

    @Override
    public void handleFrame(StompHeaders headers, Object payload) {
      messages.add(objectMapper.readTree((byte[]) payload));
    }
  }
}
