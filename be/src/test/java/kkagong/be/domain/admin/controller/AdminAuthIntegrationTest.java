package kkagong.be.domain.admin.controller;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import kkagong.be.domain.admin.entity.GuestNicknameAudit;
import kkagong.be.domain.admin.entity.GuestNicknameAudit.Action;
import kkagong.be.domain.admin.entity.GuestRetentionAudit;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.entity.OperatorRoleAudit;
import kkagong.be.domain.admin.enums.GuestRole;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.GuestNicknameAuditRepository;
import kkagong.be.domain.admin.repository.GuestRetentionAuditRepository;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.admin.repository.OperatorRoleAuditRepository;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.entity.GuestSetting;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.enums.CharacterType;
import kkagong.be.domain.guest.enums.DrinkType;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.guest.repository.GuestSettingRepository;
import kkagong.be.domain.guest.service.FocusSettlementScheduler;
import kkagong.be.domain.guest.service.FocusSettlementService;
import kkagong.be.domain.guest.service.InMemoryVisitStore;
import kkagong.be.domain.guest.service.SessionTokenGenerator;
import kkagong.be.domain.room.service.RoomService;
import kkagong.be.domain.timer.entity.TimerDurations;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.entity.TimerState.Phase;
import kkagong.be.domain.timer.entity.TimerState.Status;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.support.AbstractMessageChannel;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "server.address=127.0.0.1",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.show-sql=false",
    "spring.flyway.enabled=false",
    "kkagong.admin.bootstrap.login-id=",
    "kkagong.admin.bootstrap.password="
})
@AutoConfigureTestDatabase(replace = Replace.ANY)
@ActiveProfiles("test")
@TestInstance(Lifecycle.PER_CLASS)
class AdminAuthIntegrationTest {

  private static final String AUTH_PATH = "/api/v1/admin/auth";
  private static final String GUESTS_PATH = "/api/v1/admin/guests";
  private static final String ACTIVATION_PATH = "/api/v1/guests/me/manager-activation";
  private static final String LOGIN_ID = "test-admin";
  private static final String PASSWORD = "operator-test-password";
  private static final String ACTIVATION_PASSWORD = "activated-manager-test-password";
  private static final String COOKIE_NAME = "ADMIN_SESSION";
  private static final String CSRF_HEADER = "X-CSRF-TOKEN";
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private static final TimerDurations TIMER_DURATIONS = new TimerDurations(1500, 300, 900);

  private final HttpClient http = HttpClient.newHttpClient();
  private final WebSocketStompClient stomp = new WebSocketStompClient(new StandardWebSocketClient());
  private long operatorId;

  @LocalServerPort
  private int port;

  @Autowired
  private OperatorAccountRepository operatorAccounts;

  @Autowired
  private OperatorRoleAuditRepository roleAudits;

  @Autowired
  private GuestRetentionAuditRepository retentionAudits;

  @Autowired
  private GuestNicknameAuditRepository nicknameAudits;

  @Autowired
  private GuestRepository guestRepository;

  @Autowired
  private GuestSettingRepository guestSettings;

  @Autowired
  private RoomService roomService;

  @Autowired
  @Qualifier("brokerChannel")
  private AbstractMessageChannel brokerChannel;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @Autowired
  private InMemoryTimerStore timerStore;

  @Autowired
  private FocusSettlementService focusSettlement;

  @MockitoSpyBean
  private InMemoryVisitStore visitStore;

  @MockitoSpyBean(name = "clock")
  private Clock clock;

  @MockitoSpyBean
  private GuestStompSessionRegistry sessionRegistry;

  @MockitoSpyBean
  private FocusSettlementScheduler focusSettlementScheduler;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Autowired
  private PasswordEncoder passwordEncoder;

  @Autowired
  private SessionTokenGenerator guestTokens;

  @Autowired
  private ObjectMapper objectMapper;

  @BeforeAll
  void createOperator() {
    operatorId = operatorAccounts.saveAndFlush(
        OperatorAccount.createInitialAdmin(LOGIN_ID, passwordEncoder.encode(PASSWORD))).getOperatorId();
  }

  @AfterAll
  void closeClients() {
    stomp.stop();
    http.close();
  }

  @Test
  @DisplayName("로그인하면 204와 새 운영 세션 쿠키를 반환한다")
  void successfulLoginRotatesAdminSessionCookie() throws Exception {
    var session = newCsrfSession();

    var response = login(session.cookie(), session.token(), PASSWORD);

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(response.body()).isEmpty();
    String setCookie = adminSetCookie(response);
    assertThat(setCookie).contains("Path=/api/v1/admin", "Secure", "HttpOnly", "SameSite=Lax");
    String authenticatedCookie = cookieValue(setCookie);
    assertThat(authenticatedCookie).isNotEqualTo(session.cookie());

    // 허용되지 않은 운영 경로에서 새 쿠키는 인증된 세션, 이전 쿠키는 비인증 요청으로 판정된다.
    assertError(send(request("/api/v1/admin/unmapped").header("Cookie", authenticatedCookie)), 403);
    assertError(send(request("/api/v1/admin/unmapped").header("Cookie", session.cookie())), 401);
  }

  @Test
  @DisplayName("유효한 CSRF 토큰을 보내도 비밀번호가 틀리면 401을 반환한다")
  void invalidPasswordReturnsUnauthorized() throws Exception {
    var session = newCsrfSession();

    var response = login(session.cookie(), session.token(), "incorrect-password");

    assertError(response, 401);
    assertThat(response.headers().allValues("Set-Cookie"))
        .noneMatch(header -> header.startsWith(COOKIE_NAME + "="));
  }

  @Test
  @DisplayName("세션 쿠키와 함께 CSRF 헤더를 보내지 않으면 403을 반환한다")
  void missingCsrfTokenReturnsForbidden() throws Exception {
    var session = newCsrfSession();

    assertError(login(session.cookie(), null, PASSWORD), 403);
  }

  @Test
  @DisplayName("다른 세션에서 받은 CSRF 토큰을 보내면 403을 반환한다")
  void csrfTokenFromAnotherSessionReturnsForbidden() throws Exception {
    var first = newCsrfSession();
    var second = newCsrfSession();
    assertThat(first.cookie()).isNotEqualTo(second.cookie());

    assertError(login(first.cookie(), second.token(), PASSWORD), 403);
  }

  @Test
  @DisplayName("로그인한 세션에서 로그인 전 토큰을 다시 쓰면 403을 반환한다")
  void preLoginCsrfTokenCannotBeReused() throws Exception {
    var session = newCsrfSession();
    var response = login(session.cookie(), session.token(), PASSWORD);
    assertThat(response.statusCode()).isEqualTo(204);
    String authenticatedCookie = cookieValue(adminSetCookie(response));

    // 로그인한 세션에서 새 토큰을 발급한 뒤에도 이전 토큰의 재사용은 거부한다.
    String freshToken = csrfTokenFor(authenticatedCookie);
    assertError(login(authenticatedCookie, session.token(), PASSWORD), 403);
    assertThat(login(authenticatedCookie, freshToken, PASSWORD).statusCode()).isEqualTo(204);
  }

  @Test
  @DisplayName("로그인한 운영자의 ID와 역할을 반환한다")
  void authenticatedOperatorCanReadOwnIdAndRole() throws Exception {
    String cookie = loginAsOperator();

    assertOperator(getMe(cookie), operatorId, OperatorRole.ADMIN);
  }

  @Test
  @DisplayName("운영 세션 쿠키 없이 본인 정보를 요청하면 401을 반환한다")
  void meWithoutAdminSessionReturnsUnauthorized() throws Exception {
    assertError(send(request(AUTH_PATH + "/me")), 401);
  }

  @Test
  @DisplayName("로그아웃 요청에 CSRF 헤더가 없으면 403을 반환하고 세션을 보존한다")
  void logoutWithoutCsrfTokenReturnsForbidden() throws Exception {
    String cookie = loginAsOperator();
    // 세션에 토큰을 발급해 두고 로그아웃 요청의 헤더만 생략한다.
    csrfTokenFor(cookie);

    assertError(logout(cookie, null), 403);
    assertThat(getMe(cookie).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("다른 세션의 토큰으로 로그아웃을 요청하면 403을 반환하고 세션을 보존한다")
  void logoutWithWrongCsrfTokenReturnsForbidden() throws Exception {
    String cookie = loginAsOperator();
    csrfTokenFor(cookie);
    var otherSession = newCsrfSession();

    assertError(logout(cookie, otherSession.token()), 403);
    assertThat(getMe(cookie).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("로그아웃은 빈 204와 만료 쿠키를 반환하고 이전 세션을 폐기한다")
  void logoutExpiresCookieAndInvalidatesAdminSession() throws Exception {
    String cookie = loginAsOperator();
    String token = csrfTokenFor(cookie);

    var response = logout(cookie, token);

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(response.body()).isEmpty();
    assertThat(adminSetCookie(response))
        .contains("Max-Age=0", "Path=/api/v1/admin", "Secure", "HttpOnly", "SameSite=Lax");

    // 만료 응답을 적용하지 않고 로그인 때 받은 쿠키를 다시 보내 서버의 세션 폐기를 확인한다.
    assertError(getMe(cookie), 401);
  }

  @Test
  @DisplayName("이용자 목록은 관리자만 조회할 수 있다")
  void guestListRequiresAdministrator() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    long managerId = createPendingManager(admin).guestId();
    String managerCookie = loginAsOperator(provisionManagerCredentials(managerId));

    assertThat(send(request(GUESTS_PATH).header("Cookie", admin.cookie())).statusCode())
        .isEqualTo(200);
    assertError(send(request(GUESTS_PATH).header("Cookie", managerCookie)), 403);
    assertError(send(request(GUESTS_PATH)), 401);
  }

  @Test
  @DisplayName("닉네임의 일부를 대소문자 구분 없이 검색한다")
  void findsGuestsByPartialNickname() throws Exception {
    long firstGuestId = createGuest("myLatteOne");
    createGuest("icedCoffee");
    long secondGuestId = createGuest("newLATTE");
    String adminCookie = loginAsOperator();

    var page = readGuestPage(adminCookie, "?nickname=lAtTe");

    assertGuestPage(page, 0, 20, 2, 1, secondGuestId, firstGuestId);
  }

  @Test
  @DisplayName("게스트 ID가 일치하고 닉네임 조건도 충족하는 이용자만 반환한다")
  void findsGuestsByIdAndCombinesSearchFilters() throws Exception {
    long guestId = createGuest("findMochaA");
    createGuest("findMochaB");
    String adminCookie = loginAsOperator();
    String byId = "?guestId=" + guestId;

    assertGuestPage(readGuestPage(adminCookie, byId), 0, 20, 1, 1, guestId);
    assertGuestPage(readGuestPage(adminCookie, byId + "&nickname=Mocha"), 0, 20, 1, 1, guestId);
    assertGuestPage(readGuestPage(adminCookie, byId + "&nickname=MochaB"), 0, 20, 0, 0);
  }

  @Test
  @DisplayName("게스트 ID 내림차순으로 페이지를 나누고 검색 전체 건수를 반환한다")
  void paginatesGuestsByDescendingId() throws Exception {
    long oldestGuestId = createGuest("mugPageZ");
    long middleGuestId = createGuest("mugPageA");
    createGuest("mugOutside");
    long newestGuestId = createGuest("mugPageB");
    String adminCookie = loginAsOperator();
    String query = "?nickname=mugPage&size=2&page=";

    assertGuestPage(readGuestPage(adminCookie, query + 0), 0, 2, 3, 2, newestGuestId, middleGuestId);
    assertGuestPage(readGuestPage(adminCookie, query + 1), 1, 2, 3, 2, oldestGuestId);
    assertGuestPage(readGuestPage(adminCookie, query + 2), 2, 2, 3, 2);
  }

  @Test
  @DisplayName("이용자 상세는 관리자만 조회할 수 있고 없는 게스트는 404를 반환한다")
  void guestDetailRequiresAdministrator() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    long managerId = createPendingManager(admin).guestId();
    String managerCookie = loginAsOperator(provisionManagerCredentials(managerId));
    String detailPath = GUESTS_PATH + "/" + managerId;

    assertThat(readGuestDetail(admin.cookie(), managerId).path("role").asString()).isEqualTo("MANAGER");
    assertError(send(request(detailPath).header("Cookie", managerCookie)), 403);
    assertError(send(request(detailPath)), 401);
    assertError(send(request(GUESTS_PATH + "/" + Long.MAX_VALUE).header("Cookie", admin.cookie())),
        404);
  }

  @Test
  @DisplayName("이용자 상세에 프로필·접속 시각·만료와 개인 모드의 집중 대기 상태를 반환한다")
  void returnsGuestProfileAndSoloTimer() throws Exception {
    Guest guest = Guest.create(CharacterType.Default_Female, "상세이용자", DrinkType.CafeLatte_ICE);
    long guestId = saveGuestSession(guest).guestId();
    LocalDateTime lastSeenAt = LocalDateTime.now().minusDays(3).withNano(0);
    LocalDateTime createdAt = lastSeenAt.minusDays(7);
    LocalDateTime expiresAt = lastSeenAt.plusDays(30);
    jdbcTemplate.update("""
        UPDATE guest SET created_at = ?, last_seen_at = ?, expires_at = ? WHERE guest_id = ?
        """, createdAt, lastSeenAt, expiresAt, guestId);
    var settings = new GuestSetting(guest);
    settings.changeTimerSettings(3000, null, null, null);
    guestSettings.saveAndFlush(settings);

    String adminCookie = loginAsOperator();
    var detail = readGuestDetail(adminCookie, guestId);

    assertThat(detail.path("guestId").asLong()).isEqualTo(guestId);
    assertThat(detail.path("role").asString()).isEqualTo("USER");
    var profile = detail.path("profile");
    assertThat(profile.path("nickname").asString()).isEqualTo("상세이용자");
    assertThat(profile.path("characterType").asString()).isEqualTo("Default_Female");
    assertThat(profile.path("drinkType").asString()).isEqualTo("CafeLatte_ICE");
    var serverZone = ZoneId.systemDefault();
    assertThat(detail.path("createdAt").asString())
        .isEqualTo(createdAt.atZone(serverZone).toInstant().toString());
    assertThat(detail.path("lastSeenAt").asString())
        .isEqualTo(lastSeenAt.atZone(serverZone).toInstant().toString());
    assertThat(detail.path("expiresAt").asString())
        .isEqualTo(expiresAt.atZone(serverZone).toInstant().toString());
    assertThat(detail.path("online").isBoolean()).isTrue();
    assertThat(detail.path("online").asBoolean()).isFalse();
    var row = readGuestPage(adminCookie, "?guestId=" + guestId).path("guests").path(0);
    assertThat(row.path("createdAt")).isEqualTo(detail.path("createdAt"));
    assertThat(row.path("lastSeenAt")).isEqualTo(detail.path("lastSeenAt"));
    assertThat(row.path("expiresAt")).isEqualTo(detail.path("expiresAt"));
    assertThat(row.path("online")).isEqualTo(detail.path("online"));

    assertThat(detail.path("membership").path("mode").asString()).isEqualTo("SOLO");
    assertThat(detail.path("membership").path("assignment").isNull()).isTrue();
    var timer = detail.path("timer");
    assertThat(timer.path("phase").asString()).isEqualTo("FOCUS");
    assertThat(timer.path("status").asString()).isEqualTo("READY");
    assertThat(timer.path("durationMs").asLong()).isEqualTo(3_000_000L);
    assertThat(timer.path("endsAt").isNull()).isTrue();
    assertThat(timer.path("remainingMs").isNull()).isTrue();
    assertThat(timerStore.find(guestId)).isEmpty();
  }

  @Test
  @DisplayName("공동 모드의 방·좌석과 실행·일시정지 타이머를 반환한다")
  void returnsSharedSeatAndCurrentTimer() throws Exception {
    long guestId = createGuest();
    String adminCookie = loginAsOperator();
    var room = roomService.joinRoom(guestId);
    var seat = room.participants().get(guestId);
    Instant startedAt = Instant.now();
    long durationMs = TIMER_DURATIONS.durationMs(Phase.SHORT_BREAK);
    var running = new TimerState(UUID.randomUUID(), Phase.SHORT_BREAK, Status.RUNNING, durationMs,
        startedAt, startedAt.plusMillis(durationMs), null, TIMER_DURATIONS, 1);

    try {
      timerStore.update(guestId, ignored -> running);
      var detail = readGuestDetail(adminCookie, guestId);
      var membership = detail.path("membership");
      var assignment = membership.path("assignment");
      assertThat(membership.path("mode").asString()).isEqualTo("SHARED");
      assertThat(assignment.path("roomId").asLong()).isEqualTo(room.roomId());
      assertThat(assignment.path("seatIndex").asInt(-1)).isEqualTo(seat.seatIndex());
      assertThat(assignment.path("participationId").asString()).isEqualTo(seat.participationId().toString());

      var runningTimer = detail.path("timer");
      assertThat(runningTimer.path("phase").asString()).isEqualTo("SHORT_BREAK");
      assertThat(runningTimer.path("status").asString()).isEqualTo("RUNNING");
      assertThat(runningTimer.path("durationMs").asLong()).isEqualTo(durationMs);
      assertThat(Instant.parse(runningTimer.path("endsAt").asString())).isEqualTo(running.endsAt());
      assertThat(runningTimer.path("remainingMs").isNull()).isTrue();

      long remainingMs = 255_000L;
      var paused = new TimerState(running.intervalId(), running.phase(), Status.PAUSED, durationMs,
          null, null, remainingMs, TIMER_DURATIONS, 1);
      timerStore.update(guestId, ignored -> paused);
      var pausedDetail = readGuestDetail(adminCookie, guestId);
      var pausedTimer = pausedDetail.path("timer");
      assertThat(pausedDetail.path("membership")).isEqualTo(membership);
      assertThat(pausedTimer.path("phase").asString()).isEqualTo("SHORT_BREAK");
      assertThat(pausedTimer.path("status").asString()).isEqualTo("PAUSED");
      assertThat(pausedTimer.path("endsAt").isNull()).isTrue();
      assertThat(pausedTimer.path("remainingMs").asLong()).isEqualTo(remainingMs);
      assertThat(timerStore.find(guestId)).contains(paused);
    } finally {
      roomService.leaveRoom(guestId);
      timerStore.clearGuest(guestId, () -> {});
    }
  }

  @Test
  @DisplayName("종료 예약보다 상세 조회가 먼저 도착하면 집중 종료와 정산을 같은 응답에 반영한다")
  void completesDueFocusAndReturnsSettlementInGuestDetail() throws Exception {
    doNothing().when(focusSettlementScheduler).settleRunningFocus();
    long guestId = createGuestWithTimerSettings(false).guestId();
    String adminCookie = loginAsOperator();
    LocalDate focusDate = LocalDate.now(SEOUL);
    var focusId = new DailyFocusId(guestId, focusDate);

    try {
      // 종료 작업이 실행되기 전의 RUNNING을 저장하고 정확히 예정 종료 시각에 조회한다.
      var running = storeRunningFocus(guestId, focusDate.atTime(10, 0).atZone(SEOUL).toInstant());
      doReturn(running.endsAt()).when(clock).instant();
      assertThat(timerStore.find(guestId)).contains(running);

      var detail = readGuestDetail(adminCookie, guestId);
      var timer = detail.path("timer");
      assertThat(timer.path("phase").asString()).isEqualTo("SHORT_BREAK");
      assertThat(timer.path("status").asString()).isEqualTo("READY");
      assertThat(timer.path("durationMs").asLong()).isEqualTo(TIMER_DURATIONS.durationMs(Phase.SHORT_BREAK));
      assertThat(timer.path("endsAt").isNull()).isTrue();

      var records = detail.path("dailyFocus");
      assertThat(records.size()).isEqualTo(1);
      assertDailyFocus(records.path(0), focusDate, 1_500_000L, 0L, 1_500_000L, "PENDING");
    } finally {
      clearFocusFixtures(guestId, focusId);
    }
  }

  @Test
  @DisplayName("무응답 마감이 구간 종료보다 앞서면 상세에 집중 일시정지와 마감까지의 정산을 반환한다")
  void pausesAtEarlierInactivityDeadlineAndReturnsSettlementInGuestDetail() throws Exception {
    // 정기 검사와 정산을 보류해 상세 요청이 단절을 먼저 판정하도록 한다.
    doNothing().when(sessionRegistry).expireInactiveSessions();
    doNothing().when(focusSettlementScheduler).settleRunningFocus();
    var guest = createGuestWithTimerSettings(true);
    long guestId = guest.guestId();
    String adminCookie = loginAsOperator();
    LocalDate focusDate = LocalDate.now(SEOUL);
    var focusId = new DailyFocusId(guestId, focusDate);
    Instant startedAt = focusDate.atTime(10, 0).atZone(SEOUL).toInstant();
    Instant deadline = startedAt.plusMillis(TIMER_DURATIONS.durationMs(Phase.FOCUS) - 500);
    Instant lastSignalAt = deadline.minusSeconds(60);
    doReturn(lastSignalAt).when(clock).instant();

    StompSession tab = openGuestTab(guest);
    try {
      // 실제 STOMP 연결 확정 시각을 마지막 정상 신호로 사용한다.
      await().atMost(Duration.ofSeconds(5))
          .until(() -> sessionRegistry.hasActiveSession(guestId, lastSignalAt));
      assertThat(readGuestDetail(adminCookie, guestId).path("online").asBoolean()).isTrue();
      assertThat(readGuestPage(adminCookie, "?guestId=" + guestId)
          .path("guests").path(0).path("online").asBoolean()).isTrue();
      var running = storeRunningFocus(guestId, startedAt);
      doReturn(running.endsAt()).when(clock).instant();
      assertThat(timerStore.find(guestId)).contains(running);

      var detail = readGuestDetail(adminCookie, guestId);
      assertThat(detail.path("online").asBoolean()).isFalse();
      var timer = detail.path("timer");
      assertThat(timer.path("phase").asString()).isEqualTo("FOCUS");
      assertThat(timer.path("status").asString()).isEqualTo("PAUSED");
      assertThat(timer.path("remainingMs").asLong()).isEqualTo(500L);
      assertThat(timer.path("endsAt").isNull()).isTrue();
      assertThat(timerStore.find(guestId).orElseThrow().intervalId()).isEqualTo(running.intervalId());

      var records = detail.path("dailyFocus");
      assertThat(records.size()).isEqualTo(1);
      assertDailyFocus(records.path(0), focusDate, 1_499_500L, 0L, 1_499_500L, "PENDING");
    } finally {
      if (tab.isConnected()) {
        tab.disconnect();
      }
      clearFocusFixtures(guestId, focusId);
    }
  }

  @Test
  @DisplayName("본인의 일별 집중시간에서 저장 완료·정기 대기·재시도 대기를 구분한다")
  void returnsDailyFocusSaveStatuses() throws Exception {
    long guestId = createGuest();
    String adminCookie = loginAsOperator();
    LocalDate savedDate = LocalDate.of(2026, 12, 1);
    var savedId = new DailyFocusId(guestId, savedDate);
    var pendingId = new DailyFocusId(guestId, savedDate.plusDays(1));
    var retryId = new DailyFocusId(guestId, savedDate.plusDays(2));
    insertDailyFocus(savedId, 120_000L);
    insertDailyFocus(retryId, 90_000L);
    insertDailyFocus(new DailyFocusId(createGuest(), savedDate), 500_000L);

    try {
      settleFocus(pendingId, 0L, 45_000L);
      settleFocus(retryId, 0L, 30_000L);
      visitStore.recordRetryableFailure(retryId, Instant.now(), OptionalLong.of(30_000L));

      var records = readGuestDetail(adminCookie, guestId).path("dailyFocus");

      assertThat(records.size()).isEqualTo(3);
      assertDailyFocus(records.path(0), retryId.getFocusDate(), 120_000L, 90_000L, 30_000L, "RETRY_PENDING");
      assertDailyFocus(records.path(1), pendingId.getFocusDate(), 45_000L, 0L, 45_000L, "PENDING");
      assertDailyFocus(records.path(2), savedDate, 120_000L, 120_000L, 0L, "SAVED");
    } finally {
      clearFocusFixtures(guestId, pendingId, retryId);
    }
  }

  @Test
  @DisplayName("배치 반영 직후 메모리에 남아 있는 시간과 DB 누적을 중복 합산하지 않는다")
  void doesNotDoubleCountCommittedFocusBeforeCacheUpdate() throws Exception {
    long guestId = createGuest();
    String adminCookie = loginAsOperator();
    var focusId = new DailyFocusId(guestId, LocalDate.of(2026, 12, 4));
    insertDailyFocus(focusId, 120_000L);

    try {
      settleFocus(focusId, 0L, 60_000L);
      var snapshot = timerStore.readLocked(guestId, ignored -> visitStore.selectPersistItems(focusId))
          .orElseThrow();
      assertThat(snapshot.queryRow().totalMs()).isEqualTo(180_000L);

      // 청크가 커밋되고 아직 메모리에 반영되기 전 시점을 만든다.
      updateDailyFocus(focusId, snapshot.queryRow().totalMs());
      var saved = readGuestDetail(adminCookie, guestId).path("dailyFocus").path(0);
      assertDailyFocus(saved, focusId.getFocusDate(), 180_000L, 180_000L, 0L, "SAVED");

      settleFocus(focusId, 60_000L, 10_000L);
      var pending = readGuestDetail(adminCookie, guestId).path("dailyFocus").path(0);
      assertDailyFocus(pending, focusId.getFocusDate(), 190_000L, 180_000L, 10_000L, "PENDING");

      visitStore.applyChangesToMemory(List.of(snapshot));
      assertThat(readGuestDetail(adminCookie, guestId).path("dailyFocus").path(0)).isEqualTo(pending);
    } finally {
      clearFocusFixtures(guestId, focusId);
    }
  }

  @Test
  @DisplayName("상세 조회 도중 배치가 커밋되면 갱신된 집중시간과 첫 저장 날짜를 다시 읽는다")
  void readsUpdatedAndNewFocusRowsWhenBatchCommitsDuringDetailRequest() throws Exception {
    long guestId = createGuest();
    String adminCookie = loginAsOperator();
    LocalDate savedDate = LocalDate.of(2026, 12, 5);
    var savedId = new DailyFocusId(guestId, savedDate);
    var firstSaveId = new DailyFocusId(guestId, savedDate.plusDays(1));
    var firstReadCompleted = new CountDownLatch(1);
    var batchApplied = new CountDownLatch(1);
    insertDailyFocus(savedId, 120_000L);

    try {
      settleFocus(savedId, 0L, 60_000L);
      settleFocus(firstSaveId, 0L, 45_000L);
      var savedSnapshot = timerStore.readLocked(guestId, ignored ->
          visitStore.selectPersistItems(savedId).orElseThrow());
      var firstSaveSnapshot = timerStore.readLocked(guestId, ignored ->
          visitStore.selectPersistItems(firstSaveId).orElseThrow());
      assertThat(savedSnapshot.queryRow().totalMs()).isEqualTo(180_000L);
      assertThat(firstSaveSnapshot.queryRow().totalMs()).isEqualTo(45_000L);

      // 상세 요청을 첫 DB 조회 직후에 멈춰 다른 스레드에서 저장을 반영한다.
      doAnswer(invocation -> {
        firstReadCompleted.countDown();
        assertThat(batchApplied.await(5, SECONDS)).as("배치 저장과 메모리 반영").isTrue();
        return invocation.callRealMethod();
      }).doCallRealMethod().when(visitStore).snapshotPendingFocus(guestId);

      var detail = http.sendAsync(request(GUESTS_PATH + "/" + guestId)
          .header("Cookie", adminCookie).build(), HttpResponse.BodyHandlers.ofString());
      assertThat(firstReadCompleted.await(5, SECONDS)).as("상세의 첫 DB 조회 완료").isTrue();

      // 별도 트랜잭션에서 두 날짜를 커밋한 뒤, 실제 배치와 같은 순서로 대기분을 정리한다.
      new TransactionTemplate(transactionManager).executeWithoutResult(ignored -> {
        updateDailyFocus(savedId, savedSnapshot.queryRow().totalMs());
        insertDailyFocus(firstSaveId, firstSaveSnapshot.queryRow().totalMs());
      });
      visitStore.applyChangesToMemory(List.of(savedSnapshot, firstSaveSnapshot));
      batchApplied.countDown();

      var response = detail.get(5, SECONDS);
      assertThat(response.statusCode()).isEqualTo(200);
      var records = objectMapper.readTree(response.body()).path("data").path("dailyFocus");
      assertThat(records.size()).isEqualTo(2);
      assertDailyFocus(records.path(0), firstSaveId.getFocusDate(), 45_000L, 45_000L, 0L, "SAVED");
      assertDailyFocus(records.path(1), savedDate, 180_000L, 180_000L, 0L, "SAVED");
      verify(visitStore, times(2)).snapshotPendingFocus(guestId);
    } finally {
      batchApplied.countDown();
      clearFocusFixtures(guestId, savedId, firstSaveId);
    }
  }

  @Test
  @DisplayName("매니저 권한 부여·회수는 상세와 감사에 반영되고 회수하면 기존 세션이 폐기된다")
  void adminCanGrantAndRevokeManagerRoleWithAudit() throws Exception {
    long guestId = createGuest();
    var admin = loginWithCsrf(LOGIN_ID);

    assertRoleChange(changeRole(admin, guestId, GuestRole.MANAGER, "업무 배정"), guestId,
        GuestRole.MANAGER);
    assertThat(readGuestDetail(admin.cookie(), guestId).path("role").asString())
        .isEqualTo(GuestRole.MANAGER.name());
    var manager = operatorAccounts.findByGuestId(guestId).orElseThrow();
    assertThat(manager.getRole()).isEqualTo(OperatorRole.MANAGER);
    assertThat(manager.isEnabled()).isTrue();
    String managerLoginId = provisionManagerCredentials(guestId);
    String firstCookie = loginAsOperator(managerLoginId);
    String secondCookie = loginAsOperator(managerLoginId);
    assertThat(secondCookie).isNotEqualTo(firstCookie);
    assertOperator(getMe(firstCookie), manager.getOperatorId(), OperatorRole.MANAGER);
    assertOperator(getMe(secondCookie), manager.getOperatorId(), OperatorRole.MANAGER);

    assertRoleChange(changeRole(admin, guestId, GuestRole.USER, "업무 종료"), guestId,
        GuestRole.USER);
    assertThat(readGuestDetail(admin.cookie(), guestId).path("role").asString())
        .isEqualTo(GuestRole.USER.name());

    assertThat(operatorAccounts.findByGuestId(guestId).orElseThrow().isEnabled()).isFalse();
    assertThat(auditsFor(guestId))
        .extracting(OperatorRoleAudit::getActorOperatorId, OperatorRoleAudit::getActorRole,
            OperatorRoleAudit::getPreviousRole, OperatorRoleAudit::getNewRole,
            OperatorRoleAudit::getReason)
        .containsExactly(
            tuple(operatorId, OperatorRole.ADMIN, GuestRole.USER, GuestRole.MANAGER, "업무 배정"),
            tuple(operatorId, OperatorRole.ADMIN, GuestRole.MANAGER, GuestRole.USER, "업무 종료"));
    assertError(getMe(firstCookie), 401);
    assertError(getMe(secondCookie), 401);
    assertOperator(getMe(admin.cookie()), operatorId, OperatorRole.ADMIN);
  }

  @Test
  @DisplayName("매니저는 유효한 CSRF 토큰으로도 권한을 부여하거나 회수할 수 없다")
  void managerCannotGrantOrRevokeManagerRole() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    long managerGuestId = createGuest();
    assertRoleChange(changeRole(admin, managerGuestId, GuestRole.MANAGER, "운영 지원"),
        managerGuestId, GuestRole.MANAGER);
    var manager = loginWithCsrf(provisionManagerCredentials(managerGuestId));
    long targetGuestId = createGuest();

    assertError(changeRole(manager, targetGuestId, GuestRole.MANAGER, "권한 부여 시도"), 403);
    assertThat(operatorAccounts.findByGuestId(targetGuestId)).isEmpty();
    assertThat(auditsFor(targetGuestId)).isEmpty();

    assertRoleChange(changeRole(admin, targetGuestId, GuestRole.MANAGER, "업무 배정"),
        targetGuestId, GuestRole.MANAGER);
    assertError(changeRole(manager, targetGuestId, GuestRole.USER, "권한 회수 시도"), 403);
    assertThat(operatorAccounts.findByGuestId(targetGuestId).orElseThrow().isEnabled()).isTrue();
    assertThat(auditsFor(targetGuestId)).extracting(OperatorRoleAudit::getReason)
        .containsExactly("업무 배정");
  }

  @Test
  @DisplayName("감사 이력 저장이 실패하면 매니저 권한 변경을 롤백하고 기존 세션을 보존한다")
  void failedAuditInsertPreservesManagerRoleAndSession() throws Exception {
    long guestId = createGuest();
    var admin = loginWithCsrf(LOGIN_ID);
    assertRoleChange(changeRole(admin, guestId, GuestRole.MANAGER, "업무 배정"), guestId,
        GuestRole.MANAGER);
    String managerCookie = loginAsOperator(provisionManagerCredentials(guestId));
    var before = operatorAccounts.findByGuestId(guestId).orElseThrow();
    assertOperator(getMe(managerCookie), before.getOperatorId(), OperatorRole.MANAGER);

    // 이 게스트의 회수 감사 이력만 거부해 실제 INSERT 실패를 발생시킨다.
    jdbcTemplate.execute("""
        ALTER TABLE operator_role_audit
        ADD CONSTRAINT test_reject_role_revocation
        CHECK (guest_id <> %d OR new_role <> 'USER')
        """.formatted(guestId));
    try {
      assertError(changeRole(admin, guestId, GuestRole.USER, "업무 종료"), 500);

      var after = operatorAccounts.findByGuestId(guestId).orElseThrow();
      assertThat(after.isEnabled()).isTrue();
      assertThat(after.getSessionVersion()).isEqualTo(before.getSessionVersion());
      assertThat(auditsFor(guestId)).extracting(OperatorRoleAudit::getReason)
          .containsExactly("업무 배정");
      assertOperator(getMe(managerCookie), before.getOperatorId(), OperatorRole.MANAGER);
    } finally {
      jdbcTemplate.execute("ALTER TABLE operator_role_audit DROP CONSTRAINT test_reject_role_revocation");
    }
  }

  @Test
  @DisplayName("연장된 보관 기한은 상세에 반영되고 사유와 전후 시각은 감사에 저장된다")
  void adminCanExtendRetentionAndStoresAudit() throws Exception {
    long guestId = createGuest();
    Guest before = guestRepository.findById(guestId).orElseThrow();
    LocalDateTime newExpiresAt = before.getExpiresAt().plusDays(15);
    var admin = loginWithCsrf(LOGIN_ID);

    var response = extendRetention(admin, guestId, newExpiresAt, "  보관 기한 연장 요청  ");

    assertThat(response.statusCode()).isEqualTo(200);
    var data = objectMapper.readTree(response.body()).path("data");
    assertThat(data.path("guestId").asLong()).isEqualTo(guestId);
    assertThat(LocalDateTime.parse(data.path("expiresAt").asString())).isEqualTo(newExpiresAt);
    var detail = readGuestDetail(admin.cookie(), guestId);
    assertThat(detail.path("expiresAt").asString())
        .isEqualTo(newExpiresAt.atZone(ZoneId.systemDefault()).toInstant().toString());

    Guest after = guestRepository.findById(guestId).orElseThrow();
    assertThat(after.getExpiresAt()).isEqualTo(newExpiresAt);
    assertThat(after.getLastSeenAt()).isEqualTo(before.getLastSeenAt());
    assertThat(retentionAuditsFor(guestId))
        .extracting(GuestRetentionAudit::getActorOperatorId, GuestRetentionAudit::getActorRole,
            GuestRetentionAudit::getPreviousExpiresAt, GuestRetentionAudit::getNewExpiresAt,
            GuestRetentionAudit::getReason)
        .containsExactly(tuple(operatorId, OperatorRole.ADMIN, before.getExpiresAt(), newExpiresAt,
            "보관 기한 연장 요청"));
  }

  @Test
  @DisplayName("매니저는 유효한 CSRF 토큰으로도 보관 기한을 연장할 수 없다")
  void managerCannotExtendRetention() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    long managerId = createPendingManager(admin).guestId();
    var manager = loginWithCsrf(provisionManagerCredentials(managerId));
    long guestId = createGuest();
    LocalDateTime previousExpiresAt = guestRepository.findExpiresAtByGuestId(guestId).orElseThrow();

    assertError(extendRetention(manager, guestId, previousExpiresAt.plusDays(15), "연장 요청"), 403);

    assertNoRetentionChange(guestId, previousExpiresAt);
  }

  @Test
  @DisplayName("보관 기한 연장 요청의 CSRF 토큰이 누락되거나 불일치하면 403을 반환한다")
  void retentionExtensionRequiresMatchingCsrfToken() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    var otherSession = newCsrfSession();
    long guestId = createGuest();
    LocalDateTime previousExpiresAt = guestRepository.findExpiresAtByGuestId(guestId).orElseThrow();
    LocalDateTime newExpiresAt = previousExpiresAt.plusDays(15);

    assertError(extendRetention(new CsrfSession(admin.cookie(), null), guestId, newExpiresAt,
        "연장 요청"), 403);
    assertError(extendRetention(new CsrfSession(admin.cookie(), otherSession.token()), guestId,
        newExpiresAt, "연장 요청"), 403);

    assertNoRetentionChange(guestId, previousExpiresAt);
  }

  @Test
  @DisplayName("기존과 같거나 이른 만료 시각으로 요청하면 400을 반환한다")
  void rejectsRetentionExpirationThatDoesNotExtend() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    long guestId = createGuest();
    LocalDateTime previousExpiresAt = guestRepository.findExpiresAtByGuestId(guestId).orElseThrow();

    assertError(extendRetention(admin, guestId, previousExpiresAt, "같은 기한 요청"), 400);
    assertError(extendRetention(admin, guestId, previousExpiresAt.minusSeconds(1), "이른 기한 요청"),
        400);
    // 마이크로초 단위로 저장하면 기존과 같은 시각도 거부한다.
    assertError(extendRetention(admin, guestId, previousExpiresAt.plusNanos(1), "미세한 연장 요청"),
        400);

    assertNoRetentionChange(guestId, previousExpiresAt);
  }

  @Test
  @DisplayName("없는 게스트의 보관 기한을 연장하면 404를 반환한다")
  void retentionExtensionReturnsNotFoundForMissingGuest() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    long missingGuestId = Long.MAX_VALUE;

    assertError(extendRetention(admin, missingGuestId, LocalDateTime.now().plusDays(45), "연장 요청"),
        404);
    assertThat(retentionAuditsFor(missingGuestId)).isEmpty();
  }

  @Test
  @DisplayName("보관 기한 연장 감사 이력의 INSERT가 실패하면 만료 시각도 롤백된다")
  void failedRetentionAuditInsertRollsBackExpiration() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    long guestId = createGuest();
    LocalDateTime previousExpiresAt = guestRepository.findExpiresAtByGuestId(guestId).orElseThrow();

    // 대상 게스트의 감사 INSERT만 실패하도록 실제 DB 제약을 건다.
    jdbcTemplate.execute("""
        ALTER TABLE guest_retention_audit ADD CONSTRAINT test_reject_retention_audit
        CHECK (guest_id <> %d)
        """.formatted(guestId));
    try {
      assertError(extendRetention(admin, guestId, previousExpiresAt.plusDays(15), "연장 요청"), 500);

      assertNoRetentionChange(guestId, previousExpiresAt);
    } finally {
      jdbcTemplate.execute("ALTER TABLE guest_retention_audit DROP CONSTRAINT test_reject_retention_audit");
    }
  }

  @Test
  @DisplayName("닉네임 변경·초기화가 감사와 함께 커밋되면 상세 조회와 방 통지에 반영된다")
  void adminCanChangeAndResetNicknameWithCommittedAuditAndRoomUpdates() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    var guest = createGuestSession("기존 닉네임");
    long guestId = guest.guestId();
    String newNickname = "123456789012";
    StompSession tab = openGuestTab(guest);
    try {
      var room = roomService.joinRoom(guestId);
      UUID participationId = room.participants().get(guestId).participationId();
      var roomUpdates = subscribe(tab, roomTopic(room.roomId()));

      // 같은 세션에서 이어 보낸 요청을 받아 방 구독이 처리된 시점을 확인한다.
      var subscriptionProbe = subscribe(tab, "/user/queue/timer");
      tab.send("/app/timer/test", new byte[0]);
      JsonNode probe = subscriptionProbe.poll(5, SECONDS);
      assertThat(probe).as("STOMP 구독 확인").isNotNull();
      assertThat(probe.path("type").asString()).isEqualTo("TIMER_TEST");

      var publications = new CopyOnWriteArrayList<CommittedNickname>();
      var commitProbe = observeCommittedNickname(room.roomId(), guestId, publications);
      brokerChannel.addInterceptor(commitProbe);
      try {
        var changed = changeNickname(admin, guestId, "  " + newNickname + "  ", "  신고 확인  ");
        assertNicknameResponse(changed, guestId, newNickname);
        assertThat(readGuestDetail(admin.cookie(), guestId).path("profile").path("nickname").asString())
            .isEqualTo(newNickname);
        assertRoomNickname(roomUpdates.poll(5, SECONDS), participationId, newNickname);

        assertNicknameResponse(resetNickname(admin, guestId, "초기화 요청"), guestId, "까공이");
        assertThat(readGuestDetail(admin.cookie(), guestId).path("profile").path("nickname").asString())
            .isEqualTo("까공이");
        assertRoomNickname(roomUpdates.poll(5, SECONDS), participationId, "까공이");
        assertNicknameResponse(resetNickname(admin, guestId, "초기화 재요청"), guestId, "까공이");

        assertThat(guestRepository.findById(guestId)).map(Guest::getNickname).contains("까공이");
        assertThat(nicknameAuditsFor(guestId))
            .extracting(GuestNicknameAudit::getActorOperatorId, GuestNicknameAudit::getActorRole,
                GuestNicknameAudit::getAction, GuestNicknameAudit::getReason,
                GuestNicknameAudit::getPreviousNickname, GuestNicknameAudit::getNewNickname)
            .containsExactly(
                tuple(operatorId, OperatorRole.ADMIN, Action.CHANGE, "신고 확인", "기존 닉네임",
                    newNickname),
                tuple(operatorId, OperatorRole.ADMIN, Action.RESET, "초기화 요청", newNickname,
                    "까공이"));
        assertThat(publications).containsExactly(
            new CommittedNickname(newNickname, List.of(Action.CHANGE)),
            new CommittedNickname("까공이", List.of(Action.CHANGE, Action.RESET)));
      } finally {
        brokerChannel.removeInterceptor(commitProbe);
      }
    } finally {
      roomService.leaveRoom(guestId);
      tab.disconnect();
    }
  }

  @Test
  @DisplayName("매니저의 닉네임 변경·초기화는 유효한 CSRF 토큰으로도 403을 반환한다")
  void managerCannotChangeOrResetNickname() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    long managerId = createPendingManager(admin).guestId();
    var manager = loginWithCsrf(provisionManagerCredentials(managerId));
    long guestId = createGuest("기존 닉네임");

    assertError(changeNickname(manager, guestId, "새 닉네임", "변경 시도"), 403);
    assertError(resetNickname(manager, guestId, "초기화 시도"), 403);
    assertNoNicknameChange(guestId, "기존 닉네임");
  }

  @Test
  @DisplayName("닉네임 변경·초기화 요청의 CSRF가 누락되거나 불일치하면 403을 반환한다")
  void nicknameChangeAndResetRequireMatchingCsrfToken() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    var otherSession = newCsrfSession();
    long guestId = createGuest("기존 닉네임");

    for (var invalid : List.of(new CsrfSession(admin.cookie(), null),
        new CsrfSession(admin.cookie(), otherSession.token()))) {
      assertError(changeNickname(invalid, guestId, "새 닉네임", "변경 요청"), 403);
      assertError(resetNickname(invalid, guestId, "초기화 요청"), 403);
    }
    assertNoNicknameChange(guestId, "기존 닉네임");
  }

  @Test
  @DisplayName("공백이나 12자를 초과한 닉네임, 공백인 조치 사유는 400을 반환한다")
  void rejectsInvalidNicknameOrBlankReason() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    long guestId = createGuest("기존 닉네임");

    assertError(changeNickname(admin, guestId, "   ", "변경 요청"), 400);
    assertError(changeNickname(admin, guestId, "  1234567890123  ", "변경 요청"), 400);
    assertError(changeNickname(admin, guestId, "새 닉네임", "   "), 400);
    assertError(resetNickname(admin, guestId, "   "), 400);
    assertNoNicknameChange(guestId, "기존 닉네임");
  }

  @Test
  @DisplayName("닉네임 감사 이력 저장 실패 시 변경·초기화를 롤백하고 방 통지를 보내지 않는다")
  void failedNicknameAuditInsertRollsBackNicknameWithoutRoomUpdate() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    long guestId = createGuest("기존 닉네임");
    var room = roomService.joinRoom(guestId);
    var publications = new CopyOnWriteArrayList<CommittedNickname>();
    var commitProbe = observeCommittedNickname(room.roomId(), guestId, publications);
    brokerChannel.addInterceptor(commitProbe);
    try {
      // 대상 게스트의 감사 이력 저장만 실제 DB에서 실패시킨다.
      jdbcTemplate.execute("""
          ALTER TABLE guest_nickname_audit ADD CONSTRAINT test_reject_nickname_audit
          CHECK (guest_id <> %d)
          """.formatted(guestId));
      try {
        assertError(changeNickname(admin, guestId, "새 닉네임", "변경 요청"), 500);
        assertNoNicknameChange(guestId, "기존 닉네임");
        assertError(resetNickname(admin, guestId, "초기화 요청"), 500);
        assertNoNicknameChange(guestId, "기존 닉네임");
        assertThat(publications).as("감사 저장 실패 후 방 통지").isEmpty();
      } finally {
        jdbcTemplate.execute("ALTER TABLE guest_nickname_audit DROP CONSTRAINT test_reject_nickname_audit");
      }
    } finally {
      brokerChannel.removeInterceptor(commitProbe);
      roomService.leaveRoom(guestId);
    }
  }

  @Test
  @DisplayName("관리자만 매니저 초대를 발급할 수 있고 DB에는 코드 해시가 저장된다")
  void onlyAdminCanIssueInvitationAndStoresCodeHash() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    var target = createPendingManager(admin);
    var manager = createPendingManager(admin);
    var managerSession = loginWithCsrf(provisionManagerCredentials(manager.guestId()));
    long targetOperatorId = operatorAccounts.findByGuestId(target.guestId()).orElseThrow()
        .getOperatorId();

    assertError(requestInvitation(newCsrfSession(), target.guestId()), 401);
    assertError(requestInvitation(managerSession, target.guestId()), 403);
    assertThat(jdbcTemplate.queryForObject("""
        SELECT count(*) FROM manager_invitation WHERE operator_id = ?
        """, Long.class, targetOperatorId)).isZero();

    String code = issueInvitation(admin, target.guestId());

    var stored = storedInvitation(target.guestId());
    assertThat(stored.issuerId()).isEqualTo(operatorId);
    assertThat(stored.codeHash()).isEqualTo(guestTokens.hashForLookup(code)).isNotEqualTo(code);
    assertThat(stored.consumedAt()).isNull();
  }

  @Test
  @DisplayName("유효한 게스트 쿠키와 CSRF 토큰으로도 다른 매니저의 초대를 수락할 수 없다")
  void otherGuestCannotAcceptInvitation() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    var target = createPendingManager(admin);
    var other = createPendingManager(admin);
    String targetCode = issueInvitation(admin, target.guestId());
    issueInvitation(admin, other.guestId());
    var otherCsrf = activationCsrfFor(other);

    assertError(acceptInvitation(otherCsrf, targetCode, "wrong-guest-" + other.guestId()), 403);

    assertInvitationPending(target.guestId());
    assertInvitationPending(other.guestId());
  }

  @Test
  @DisplayName("수락 요청에 CSRF 헤더가 없거나 쿠키와 일치하지 않으면 코드가 사용되지 않는다")
  void activationRequiresMatchingCsrfToken() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    var target = createPendingManager(admin);
    String code = issueInvitation(admin, target.guestId());
    var first = activationCsrfFor(target);
    var second = activationCsrfFor(target);
    assertThat(second.cookie()).isNotEqualTo(first.cookie());
    String loginId = "csrf-manager-" + target.guestId();

    assertError(acceptInvitation(new CsrfSession(first.cookie(), null), code, loginId), 403);
    assertError(acceptInvitation(new CsrfSession(first.cookie(), second.token()), code, loginId), 403);
    assertError(acceptInvitation(new CsrfSession(target.cookie(), first.token()), code, loginId), 403);

    assertInvitationPending(target.guestId());
  }

  @Test
  @DisplayName("만료된 매니저 초대는 수락해도 코드와 로그인 정보가 변경되지 않는다")
  void expiredInvitationCannotBeAccepted() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    var target = createPendingManager(admin);
    String code = issueInvitation(admin, target.guestId());
    long targetOperatorId = operatorAccounts.findByGuestId(target.guestId()).orElseThrow()
        .getOperatorId();
    // 기다리지 않고 해당 초대의 만료 시각을 발급 시각으로 앞당긴다.
    assertThat(jdbcTemplate.update("""
        UPDATE manager_invitation SET expires_at = issued_at WHERE operator_id = ?
        """, targetOperatorId)).isEqualTo(1);

    assertError(acceptInvitation(activationCsrfFor(target), code, "expired-" + target.guestId()), 403);

    assertInvitationPending(target.guestId());
  }

  @Test
  @DisplayName("권한을 회수하거나 이후 다시 부여해도 이전 초대를 수락할 수 없다")
  void revokedManagerCannotAcceptPreviouslyIssuedInvitation() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    var target = createPendingManager(admin);
    String code = issueInvitation(admin, target.guestId());
    var guestCsrf = activationCsrfFor(target);
    String loginId = "revoked-manager-" + target.guestId();

    assertRoleChange(changeRole(admin, target.guestId(), GuestRole.USER, "업무 종료"),
        target.guestId(), GuestRole.USER);
    assertError(acceptInvitation(guestCsrf, code, loginId), 403);

    assertRoleChange(changeRole(admin, target.guestId(), GuestRole.MANAGER, "업무 재배정"),
        target.guestId(), GuestRole.MANAGER);
    assertError(acceptInvitation(guestCsrf, code, loginId), 403);
    assertInvitationPending(target.guestId());
  }

  @Test
  @DisplayName("초대를 수락하면 매니저로 로그인할 수 있고 사용한 코드는 재사용할 수 없다")
  void acceptedInvitationEnablesManagerLoginAndCannotBeReused() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    var target = createPendingManager(admin);
    String code = issueInvitation(admin, target.guestId());
    var guestCsrf = activationCsrfFor(target);
    String loginId = "activated-manager-" + target.guestId();

    var response = acceptInvitation(guestCsrf, code, loginId);

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(response.body()).isEmpty();
    var activated = operatorAccounts.findByGuestId(target.guestId()).orElseThrow();
    assertThat(activated.getLoginId()).isEqualTo(loginId);
    assertThat(activated.getPasswordHash()).isNotEqualTo(ACTIVATION_PASSWORD);
    assertThat(passwordEncoder.matches(ACTIVATION_PASSWORD, activated.getPasswordHash())).isTrue();
    var consumedAt = storedInvitation(target.guestId()).consumedAt();
    assertThat(consumedAt).isNotNull();
    String managerCookie = loginAsOperator(loginId, ACTIVATION_PASSWORD);
    assertOperator(getMe(managerCookie), activated.getOperatorId(), OperatorRole.MANAGER);

    assertError(acceptInvitation(guestCsrf, code, "replayed-" + loginId), 403);
    assertThat(storedInvitation(target.guestId()).consumedAt()).isEqualTo(consumedAt);
    assertThat(operatorAccounts.findByGuestId(target.guestId()).orElseThrow().getLoginId())
        .isEqualTo(loginId);
  }

  @Test
  @DisplayName("로그인 ID 저장이 실패해도 코드는 미사용 상태로 남아 다시 수락할 수 있다")
  void failedCredentialSaveLeavesInvitationUnused() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    var target = createPendingManager(admin);
    String code = issueInvitation(admin, target.guestId());
    var guestCsrf = activationCsrfFor(target);

    // 최초 관리자가 이미 쓰는 로그인 ID로 DB의 UNIQUE 제약 위반을 발생시킨다.
    assertError(acceptInvitation(guestCsrf, code, LOGIN_ID), 409);
    assertInvitationPending(target.guestId());

    var retried = acceptInvitation(guestCsrf, code, "retried-manager-" + target.guestId());
    assertThat(retried.statusCode()).isEqualTo(204);
    assertThat(storedInvitation(target.guestId()).consumedAt()).isNotNull();
  }

  private long createGuest() {
    return createGuest(null);
  }

  private long createGuest(String nickname) {
    return createGuestSession(nickname).guestId();
  }

  private GuestSession createGuestSession() {
    return createGuestSession(null);
  }

  private GuestSession createGuestSession(String nickname) {
    return saveGuestSession(Guest.create(null, nickname, null));
  }

  private GuestSession createGuestWithTimerSettings(boolean autoTransition) {
    Guest guest = Guest.create(null, null, null);
    var session = saveGuestSession(guest);
    var settings = new GuestSetting(guest);
    settings.changeTimerSettings(null, null, null, autoTransition);
    guestSettings.saveAndFlush(settings);
    return session;
  }

  private GuestSession saveGuestSession(Guest guest) {
    String token = guestTokens.generate();
    String tokenHash = guestTokens.hashForLookup(token);
    guest.assignToken(tokenHash);
    long guestId = guestRepository.saveAndFlush(guest).getGuestId();
    // 직접 만든 게스트도 HTTP 세션 인증을 거칠 수 있도록 토큰과 기한을 함께 저장한다.
    new TransactionTemplate(transactionManager).executeWithoutResult(ignored -> jdbcTemplate.update("""
        INSERT INTO guest_session (guest_id, token_hash, created_at, expires_at)
        SELECT guest_id, auth_token_hash, last_seen_at, expires_at FROM guest WHERE guest_id = ?
        """, guestId));
    return new GuestSession(guestId, "guestId=" + token);
  }

  private void insertDailyFocus(DailyFocusId focusId, long totalMs) {
    jdbcTemplate.update("""
        INSERT INTO daily_focus (guest_id, focus_date, total_focus_ms, created_at, last_modified_at)
        VALUES (?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
        """, focusId.getGuestId(), focusId.getFocusDate(), totalMs);
  }

  private void updateDailyFocus(DailyFocusId focusId, long totalMs) {
    assertThat(jdbcTemplate.update("""
        UPDATE daily_focus SET total_focus_ms = ? WHERE guest_id = ? AND focus_date = ?
        """, totalMs, focusId.getGuestId(), focusId.getFocusDate())).isEqualTo(1);
  }

  private void settleFocus(DailyFocusId focusId, long startedAfterMidnightMs, long elapsedMs) {
    Instant startedAt = focusId.getFocusDate().atStartOfDay(SEOUL).toInstant()
        .plusMillis(startedAfterMidnightMs);
    Instant endsAt = startedAt.plusMillis(elapsedMs);
    var state = new TimerState(UUID.randomUUID(), Phase.FOCUS, Status.RUNNING,
        TIMER_DURATIONS.durationMs(Phase.FOCUS), startedAt, endsAt, null, TIMER_DURATIONS, 0);
    timerStore.update(focusId.getGuestId(), ignored -> state);
    focusSettlement.settle(focusId.getGuestId(), endsAt);
    // 저장 상태 조회용 집중시간을 준비한 뒤 타이머는 대기 상태로 돌려놓는다.
    timerStore.update(focusId.getGuestId(), ignored -> new TimerState(null, Phase.FOCUS, Status.READY,
        state.durationMs(), null, null, null, TIMER_DURATIONS, 0));
  }

  private TimerState storeRunningFocus(long guestId, Instant startedAt) {
    long durationMs = TIMER_DURATIONS.durationMs(Phase.FOCUS);
    var running = new TimerState(UUID.randomUUID(), Phase.FOCUS, Status.RUNNING, durationMs,
        startedAt, startedAt.plusMillis(durationMs), null, TIMER_DURATIONS, 0);
    return timerStore.update(guestId, ignored -> running);
  }

  private void clearFocusFixtures(long guestId, DailyFocusId... ids) {
    timerStore.clearGuest(guestId, () -> {
      for (DailyFocusId id : ids) {
        visitStore.removePendingWritesById(id);
        visitStore.clearRetryableFailure(id);
      }
    });
  }

  private GuestSession createPendingManager(CsrfSession admin) throws Exception {
    var guest = createGuestSession();
    assertRoleChange(changeRole(admin, guest.guestId(), GuestRole.MANAGER, "업무 배정"),
        guest.guestId(), GuestRole.MANAGER);
    return guest;
  }

  private String provisionManagerCredentials(long guestId) {
    // 매니저 권한 부여와 별도로 발급된 운영 로그인 정보를 테스트에서 준비한다.
    String loginId = "test-manager-" + guestId;
    assertThat(jdbcTemplate.update("""
        UPDATE operator_account SET login_id = ?, password_hash = ? WHERE guest_id = ?
        """, loginId, passwordEncoder.encode(PASSWORD), guestId)).isEqualTo(1);
    return loginId;
  }

  private List<OperatorRoleAudit> auditsFor(long guestId) {
    return roleAudits.findAll(Sort.by("id")).stream()
        .filter(audit -> audit.getGuestId().equals(guestId))
        .toList();
  }

  private List<GuestRetentionAudit> retentionAuditsFor(long guestId) {
    return retentionAudits.findAll().stream()
        .filter(audit -> audit.getGuestId().equals(guestId))
        .toList();
  }

  private List<GuestNicknameAudit> nicknameAuditsFor(long guestId) {
    return nicknameAudits.findAll(Sort.by("id")).stream()
        .filter(audit -> audit.getGuestId().equals(guestId))
        .toList();
  }

  private ChannelInterceptor observeCommittedNickname(long roomId, long guestId,
      List<CommittedNickname> publications) {
    var committedRead = new TransactionTemplate(transactionManager);
    committedRead.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    committedRead.setReadOnly(true);
    String destination = roomTopic(roomId);
    return new ChannelInterceptor() {
      @Override
      public Message<?> preSend(Message<?> message, MessageChannel channel) {
        if (destination.equals(SimpMessageHeaderAccessor.getDestination(message.getHeaders()))) {
          // 브로커 발행 시 별도 트랜잭션에서 보이는 닉네임과 감사 이력을 확인한다.
          publications.add(committedRead.execute(status -> {
            String nickname = guestRepository.findById(guestId).orElseThrow().getNickname();
            List<Action> actions = nicknameAuditsFor(guestId).stream()
                .map(GuestNicknameAudit::getAction)
                .toList();
            return new CommittedNickname(nickname, actions);
          }));
        }
        return message;
      }
    };
  }

  private StompSession openGuestTab(GuestSession guest) throws Exception {
    var headers = new WebSocketHttpHeaders();
    headers.add("Cookie", guest.cookie());
    return stomp.connectAsync("ws://127.0.0.1:" + port + "/ws-stomp", headers, new StompHeaders(),
        new StompSessionHandlerAdapter() {}).get(5, SECONDS);
  }

  private String roomTopic(long roomId) {
    return "/topic/rooms/" + roomId;
  }

  private BlockingQueue<JsonNode> subscribe(StompSession session, String destination) {
    var frames = new LinkedBlockingQueue<JsonNode>();
    session.subscribe(destination, new StompFrameHandler() {
      @Override
      public Type getPayloadType(StompHeaders headers) {
        return byte[].class;
      }

      @Override
      public void handleFrame(StompHeaders headers, Object payload) {
        frames.add(objectMapper.readTree((byte[]) payload));
      }
    });
    return frames;
  }

  private CsrfSession loginWithCsrf(String loginId) throws Exception {
    String cookie = loginAsOperator(loginId);
    return new CsrfSession(cookie, csrfTokenFor(cookie));
  }

  private String loginAsOperator() throws Exception {
    return loginAsOperator(LOGIN_ID);
  }

  private String loginAsOperator(String loginId) throws Exception {
    return loginAsOperator(loginId, PASSWORD);
  }

  private String loginAsOperator(String loginId, String password) throws Exception {
    var session = newCsrfSession();
    var response = login(session.cookie(), session.token(), loginId, password);
    assertThat(response.statusCode()).isEqualTo(204);
    return cookieValue(adminSetCookie(response));
  }

  private CsrfSession newCsrfSession() throws Exception {
    var response = send(request(AUTH_PATH + "/csrf"));
    return new CsrfSession(cookieValue(adminSetCookie(response)), readCsrfToken(response));
  }

  private String csrfTokenFor(String cookie) throws Exception {
    return readCsrfToken(send(request(AUTH_PATH + "/csrf").header("Cookie", cookie)));
  }

  private String readCsrfToken(HttpResponse<String> response) {
    assertThat(response.statusCode()).isEqualTo(200);
    var data = objectMapper.readTree(response.body()).path("data");
    assertThat(data.path("headerName").asString()).isEqualTo(CSRF_HEADER);
    String token = data.path("token").asString();
    assertThat(token).isNotBlank();
    return token;
  }

  private HttpResponse<String> login(String cookie, String token, String password) throws Exception {
    return login(cookie, token, LOGIN_ID, password);
  }

  private HttpResponse<String> login(String cookie, String token, String loginId, String password)
      throws Exception {
    String body = objectMapper.writeValueAsString(Map.of("loginId", loginId, "password", password));
    var request = request(AUTH_PATH + "/login")
        .header("Content-Type", "application/json")
        .header("Cookie", cookie)
        .POST(HttpRequest.BodyPublishers.ofString(body));
    if (token != null) {
      request.header(CSRF_HEADER, token);
    }
    return send(request);
  }

  private HttpResponse<String> getMe(String cookie) throws Exception {
    return send(request(AUTH_PATH + "/me").header("Cookie", cookie));
  }

  private JsonNode readGuestPage(String cookie, String query) throws Exception {
    var response = send(request(GUESTS_PATH + query).header("Cookie", cookie));
    assertThat(response.statusCode()).isEqualTo(200);
    return objectMapper.readTree(response.body()).path("data");
  }

  private JsonNode readGuestDetail(String cookie, long guestId) throws Exception {
    var response = send(request(GUESTS_PATH + "/" + guestId).header("Cookie", cookie));
    assertThat(response.statusCode()).isEqualTo(200);
    return objectMapper.readTree(response.body()).path("data");
  }

  private HttpResponse<String> changeRole(CsrfSession session, long guestId, GuestRole role,
      String reason) throws Exception {
    String body = objectMapper.writeValueAsString(Map.of("role", role.name(), "reason", reason));
    return send(request("/api/v1/admin/guests/" + guestId + "/role")
        .header("Content-Type", "application/json")
        .header("Cookie", session.cookie())
        .header(CSRF_HEADER, session.token())
        .method("PATCH", HttpRequest.BodyPublishers.ofString(body)));
  }

  private HttpResponse<String> extendRetention(CsrfSession session, long guestId,
      LocalDateTime expiresAt, String reason) throws Exception {
    String body = objectMapper.writeValueAsString(Map.of("expiresAt", expiresAt, "reason", reason));
    var request = request(GUESTS_PATH + "/" + guestId + "/retention")
        .header("Content-Type", "application/json")
        .header("Cookie", session.cookie())
        .method("PATCH", HttpRequest.BodyPublishers.ofString(body));
    if (session.token() != null) {
      request.header(CSRF_HEADER, session.token());
    }
    return send(request);
  }

  private HttpResponse<String> changeNickname(CsrfSession session, long guestId, String nickname,
      String reason) throws Exception {
    return sendNicknameRequest(session, "PATCH", GUESTS_PATH + "/" + guestId + "/nickname",
        Map.of("nickname", nickname, "reason", reason));
  }

  private HttpResponse<String> resetNickname(CsrfSession session, long guestId, String reason)
      throws Exception {
    return sendNicknameRequest(session, "POST", GUESTS_PATH + "/" + guestId + "/nickname/reset",
        Map.of("reason", reason));
  }

  private HttpResponse<String> sendNicknameRequest(CsrfSession session, String method, String path,
      Map<String, String> payload) throws Exception {
    String body = objectMapper.writeValueAsString(payload);
    var request = request(path)
        .header("Content-Type", "application/json")
        .header("Cookie", session.cookie())
        .method(method, HttpRequest.BodyPublishers.ofString(body));
    if (session.token() != null) {
      request.header(CSRF_HEADER, session.token());
    }
    return send(request);
  }

  private HttpResponse<String> requestInvitation(CsrfSession session, long guestId) throws Exception {
    return send(request("/api/v1/admin/guests/" + guestId + "/manager-invitations")
        .header("Cookie", session.cookie())
        .header(CSRF_HEADER, session.token())
        .POST(HttpRequest.BodyPublishers.noBody()));
  }

  private String issueInvitation(CsrfSession admin, long guestId) throws Exception {
    var response = requestInvitation(admin, guestId);
    assertThat(response.statusCode()).isEqualTo(200);
    var data = objectMapper.readTree(response.body()).path("data");
    String code = data.path("code").asString();
    assertThat(code).hasSize(64);
    assertThat(data.path("expiresAt").asString()).isNotBlank();
    return code;
  }

  private CsrfSession activationCsrfFor(GuestSession guest) throws Exception {
    var response = send(request(ACTIVATION_PATH + "/csrf").header("Cookie", guest.cookie()));
    String token = readCsrfToken(response);
    String csrfCookie = cookieValue(setCookie(response, "__Host-MANAGER_ACTIVATION_CSRF"));
    return new CsrfSession(guest.cookie() + "; " + csrfCookie, token);
  }

  private HttpResponse<String> acceptInvitation(CsrfSession session, String code, String loginId)
      throws Exception {
    String body = objectMapper.writeValueAsString(
        Map.of("code", code, "loginId", loginId, "password", ACTIVATION_PASSWORD));
    var activation = request(ACTIVATION_PATH)
        .header("Content-Type", "application/json")
        .header("Cookie", session.cookie())
        .POST(HttpRequest.BodyPublishers.ofString(body));
    if (session.token() != null) {
      activation.header(CSRF_HEADER, session.token());
    }
    return send(activation);
  }

  private StoredInvitation storedInvitation(long guestId) {
    return jdbcTemplate.queryForObject("""
        SELECT i.code_hash, i.issued_by_operator_id, i.consumed_at
        FROM manager_invitation i JOIN operator_account a ON a.id = i.operator_id
        WHERE a.guest_id = ?
        """, (row, index) -> new StoredInvitation(row.getString("code_hash"),
        row.getLong("issued_by_operator_id"), row.getObject("consumed_at", OffsetDateTime.class)),
        guestId);
  }

  private void assertInvitationPending(long guestId) {
    assertThat(storedInvitation(guestId).consumedAt()).isNull();
    var account = operatorAccounts.findByGuestId(guestId).orElseThrow();
    assertThat(account.getLoginId()).isNull();
    assertThat(account.getPasswordHash()).isNull();
  }

  private HttpResponse<String> logout(String cookie, String token) throws Exception {
    var request = request(AUTH_PATH + "/logout")
        .header("Cookie", cookie)
        .POST(HttpRequest.BodyPublishers.noBody());
    if (token != null) {
      request.header(CSRF_HEADER, token);
    }
    return send(request);
  }

  private HttpRequest.Builder request(String path) {
    return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
        .timeout(Duration.ofSeconds(10));
  }

  private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private String adminSetCookie(HttpResponse<String> response) {
    return setCookie(response, COOKIE_NAME);
  }

  private String setCookie(HttpResponse<String> response, String cookieName) {
    return response.headers().allValues("Set-Cookie").stream()
        .filter(header -> header.startsWith(cookieName + "="))
        .findFirst()
        .orElseThrow();
  }

  private String cookieValue(String setCookie) {
    return setCookie.split(";", 2)[0];
  }

  private void assertError(HttpResponse<String> response, int status) {
    assertThat(response.statusCode()).isEqualTo(status);
    assertThat(objectMapper.readTree(response.body()).path("code").asInt()).isEqualTo(status);
  }

  private void assertNoRetentionChange(long guestId, LocalDateTime previousExpiresAt) {
    assertThat(guestRepository.findExpiresAtByGuestId(guestId)).contains(previousExpiresAt);
    assertThat(retentionAuditsFor(guestId)).isEmpty();
  }

  private void assertNoNicknameChange(long guestId, String previousNickname) {
    assertThat(guestRepository.findById(guestId)).map(Guest::getNickname).contains(previousNickname);
    assertThat(nicknameAuditsFor(guestId)).isEmpty();
  }

  private void assertNicknameResponse(HttpResponse<String> response, long guestId, String nickname) {
    assertThat(response.statusCode()).isEqualTo(200);
    var data = objectMapper.readTree(response.body()).path("data");
    assertThat(data.path("guestId").asLong()).isEqualTo(guestId);
    assertThat(data.path("nickname").asString()).isEqualTo(nickname);
  }

  private void assertRoomNickname(JsonNode update, UUID participationId, String nickname) {
    assertThat(update).as("닉네임 변경 방 통지").isNotNull();
    assertThat(update.path("type").asString()).isEqualTo("ROOM_MEMBER_UPDATED");
    var data = update.path("data");
    assertThat(data.path("participationId").asString()).isEqualTo(participationId.toString());
    assertThat(data.path("profile").path("nickname").asString()).isEqualTo(nickname);
  }

  private void assertGuestPage(JsonNode data, int page, int size, long totalElements, int totalPages,
      Long... guestIds) {
    assertThat(data.path("page").asInt(-1)).isEqualTo(page);
    assertThat(data.path("size").asInt(-1)).isEqualTo(size);
    assertThat(data.path("totalElements").asLong(-1)).isEqualTo(totalElements);
    assertThat(data.path("totalPages").asInt(-1)).isEqualTo(totalPages);

    var rows = data.path("guests");
    assertThat(rows.isArray()).isTrue();
    assertThat(rows.valueStream().map(row -> row.path("guestId").asLong()).toList())
        .containsExactly(guestIds);
  }

  private void assertDailyFocus(JsonNode record, LocalDate date, long totalMs, long savedMs,
      long pendingMs, String status) {
    assertThat(record.path("focusDate").asString()).isEqualTo(date.toString());
    assertThat(record.path("totalFocusMs").asLong(-1)).isEqualTo(totalMs);
    assertThat(record.path("savedFocusMs").asLong(-1)).isEqualTo(savedMs);
    assertThat(record.path("pendingFocusMs").asLong(-1)).isEqualTo(pendingMs);
    assertThat(record.path("saveStatus").asString()).isEqualTo(status);
  }

  private void assertOperator(HttpResponse<String> response, long id, OperatorRole role) {
    assertThat(response.statusCode()).isEqualTo(200);
    var data = objectMapper.readTree(response.body()).path("data");
    assertThat(data.path("operatorId").asLong()).isEqualTo(id);
    assertThat(data.path("role").asString()).isEqualTo(role.name());
  }

  private void assertRoleChange(HttpResponse<String> response, long guestId, GuestRole role) {
    assertThat(response.statusCode()).isEqualTo(200);
    var data = objectMapper.readTree(response.body()).path("data");
    assertThat(data.path("guestId").asLong()).isEqualTo(guestId);
    assertThat(data.path("role").asString()).isEqualTo(role.name());
  }

  private record CsrfSession(String cookie, String token) {
  }

  private record GuestSession(long guestId, String cookie) {
  }

  private record CommittedNickname(String nickname, List<Action> actions) {
  }

  private record StoredInvitation(String codeHash, long issuerId, OffsetDateTime consumedAt) {
  }
}
