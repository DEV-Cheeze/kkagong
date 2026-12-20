package kkagong.be.domain.guest.controller;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mockStatic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import kkagong.be.domain.admin.dto.request.AdminIpBlockRequest;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.event.IpAddressBlocked;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.admin.service.AdminIpBlockService;
import kkagong.be.domain.admin.service.GuestRetentionService;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.event.GuestVisitRecorded;
import kkagong.be.domain.guest.repository.GuestLastAccessIpRepository;
import kkagong.be.domain.guest.service.GuestAccessIpCleanupScheduler;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.domain.guest.service.SessionTokenGenerator;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.socket.CloseStatus;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "server.address=127.0.0.1",
    "spring.jpa.show-sql=false",
    "kkagong.guest.expiration-cleanup-cron=-",
    "kkagong.guest.access-ip-cleanup-cron=-"
})
@AutoConfigureTestDatabase(replace = Replace.NONE)
@AutoConfigureMockMvc
@ActiveProfiles("postgresql")
class GuestLastAccessIpPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER =
      System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD =
      System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final String SCHEMA = "guest_access_ip_" + UUID.randomUUID().toString().replace("-", "");
  private static final String SIGNUP_PATH = "/api/v1/guests/signup";
  private static final String ME_PATH = "/api/v1/guests/me";
  private static final String TIMER_PATH = "/api/v1/timer";
  private static final String ADMIN_AUTH_PATH = "/api/v1/admin/auth";
  private static final String ADMIN_GUESTS_PATH = "/api/v1/admin/guests";
  private static final String ADMIN_IP_BLOCKS_PATH = "/api/v1/admin/ip-blocks";
  private static final String IP_BLOCK_HISTORY_PATH = ADMIN_IP_BLOCKS_PATH + "/history";
  private static final String IP_REVEAL_PATH = ADMIN_GUESTS_PATH + "/{guestId}/last-access-ip/reveal";
  private static final String ADMIN_LOGIN_ID = "access-ip-detail-admin";
  private static final String ADMIN_PASSWORD = "access-ip-detail-test-password";
  private static final String REVEAL_REASON = "신고 접수 내용 확인";
  private static final String REVEAL_BODY = """
      {"reason":"  %s  "}
      """.formatted(REVEAL_REASON);
  private static final String COOKIE_NAME = "guestId";
  private static final String LEGACY_NICKNAME = "V40 이전 게스트";
  private static final String LEGACY_TOKEN = "a".repeat(64);
  private static final String IPV4 = "192.0.2.17";
  private static final String IPV6 = "2001:db8::17";
  private static final String TRUSTED_IPV4_PROXY = "198.51.100.10";
  private static final String TRUSTED_IPV6_PROXY = "2001:db8:1::10";
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private static final HttpClient STOMP_HTTP = HttpClient.newHttpClient();

  @LocalServerPort
  private int port;

  @Autowired
  private MockMvc mvc;

  @Autowired
  private GuestService guestService;

  @Autowired
  private SessionTokenGenerator guestTokens;

  @Autowired
  private GuestRetentionService retentionService;

  @Autowired
  private AdminIpBlockService adminIpBlocks;

  @Autowired
  private OperatorAccountRepository operatorAccounts;

  @Autowired
  private PasswordEncoder passwordEncoder;

  @Autowired
  private GuestLastAccessIpRepository lastAccessIps;

  @Autowired
  private JdbcTemplate jdbc;

  @PersistenceContext
  private EntityManager entityManager;

  @Autowired
  private ApplicationEventPublisher events;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @Autowired
  @Qualifier("guestAccessIpExecutor")
  private ThreadPoolTaskExecutor ipExecutor;

  @Autowired
  private MeterRegistry meters;

  @Autowired
  private ObjectMapper objectMapper;

  @MockitoSpyBean(name = "clock")
  private Clock clock;

  @MockitoSpyBean
  private GuestStompSessionRegistry stompSessions;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    // 기존 가입 데이터를 V38·V39로 이관한 상태에서 앱을 시작해 V40으로 업그레이드한다.
    prepareLegacyGuestBeforeV40();
    registry.add("spring.datasource.url", GuestLastAccessIpPostgresIntegrationTest::jdbcUrl);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
    registry.add("kkagong.admin.bootstrap.login-id", () -> ADMIN_LOGIN_ID);
    registry.add("kkagong.admin.bootstrap.password", () -> ADMIN_PASSWORD);
    // 실제 WebSocket 테스트에서는 루프백 접속을 프록시로 두고 탭마다 다른 IP를 전달한다.
    registry.add("kkagong.network.trusted-proxies", () -> TRUSTED_IPV4_PROXY + ", 2001:db8:1::/48, 127.0.0.1");
  }

  private static void prepareLegacyGuestBeforeV40() {
    var dataSource = new DriverManagerDataSource(jdbcUrl(), POSTGRES_USER, POSTGRES_PASSWORD);
    var migration = Flyway.configure().dataSource(dataSource).schemas(SCHEMA);
    migration.target("37").load().migrate();
    var beforeUpgrade = new JdbcTemplate(dataSource);
    String hash = new SessionTokenGenerator().hashForLookup(LEGACY_TOKEN);
    long guestId = beforeUpgrade.queryForObject("""
        INSERT INTO guest (auth_token_hash, nickname, character_type, drink_type, last_seen_at, expires_at)
        VALUES (?, ?, 'Default_Male', 'Americano_ICE', CURRENT_TIMESTAMP - INTERVAL '1 day',
            CURRENT_TIMESTAMP + INTERVAL '29 days') RETURNING guest_id
        """, Long.class, hash, LEGACY_NICKNAME);
    beforeUpgrade.update("INSERT INTO guest_setting (guest_id) VALUES (?)", guestId);
    migration.target("39").load().migrate();
  }

  @BeforeEach
  void clearIpBlockFixtures() {
    // 각 테스트의 차단 규칙과 이력만 해당 테스트의 HTTP 요청에 반영한다.
    new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
      jdbc.update("DELETE FROM ip_block_audit");
      jdbc.update("DELETE FROM ip_block");
    });
  }

  @AfterEach
  void awaitIpWrites() throws Exception {
    // 큐가 비면 마지막 작업 뒤에 확인 작업을 넣어 실행 중인 저장까지 기다린다.
    await().atMost(Duration.ofSeconds(5)).until(() -> ipExecutor.getQueueSize() == 0);
    ipExecutor.submit(() -> {}).get(5, SECONDS);
  }

  @AfterAll
  static void dropTestSchema() {
    STOMP_HTTP.close();
    var cleanup = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  @DisplayName("V40 적용 후 이관된 기존 쿠키로 같은 게스트의 HTTP와 STOMP에 인증된다")
  void existingCookieAuthenticatesHttpAndStompAfterV40() throws Exception {
    long guestId = guestIdOf(LEGACY_NICKNAME);
    var legacy = new GuestSession(guestId, LEGACY_NICKNAME, new Cookie(COOKIE_NAME, LEGACY_TOKEN));
    String hash = tokenHash(legacy);
    assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '40'", Boolean.class))
        .isTrue();
    assertThat(legacyTokenHash(guestId)).isEqualTo(hash);
    var before = storedSession(hash);
    assertThat(before).containsEntry("guest_id", guestId);

    revisit(legacy, IPV4);
    // 재방문은 이관한 기존 세션을 연장한다. 같은 쿠키로 STOMP 구독과 전송까지 확인한다.
    assertThat(storedSession(hash)).containsEntry("id", before.get("id"));
    try (var tab = openStompTab(legacy, IPV4)) {
      assertStompResponds(tab);
    }
  }

  @Test
  @DisplayName("가입 세션을 저장하고 재방문에서 같은 토큰의 만료만 연장한다")
  void signupAndRevisitPersistOnlyTheMatchingSession() throws Exception {
    GuestSession guest = signUp("세션 갱신", IPV4);
    String tokenHash = tokenHash(guest);
    assertThat(legacyTokenHash(guest.guestId())).isNull();
    var issued = storedSession(tokenHash);
    assertThat(tokenHash).isNotEqualTo(guest.cookie().getValue());
    assertThat(issued).containsEntry("guest_id", guest.guestId())
        .containsEntry("expires_at", Timestamp.from(expiresAt(guest.guestId())));

    // 레거시 게스트 행에 없는 별도 기기의 토큰을 세션에만 발급한다.
    String otherToken = guestTokens.generate();
    String otherHash = guestTokens.hashForLookup(otherToken);
    new TransactionTemplate(transactionManager).executeWithoutResult(ignored -> {
      jdbc.update("""
          INSERT INTO guest_session (guest_id, token_hash, expires_at)
          VALUES (?, ?, CURRENT_TIMESTAMP + INTERVAL '1 day')
          """, guest.guestId(), otherHash);
      // 관리자 연장을 포함한 게스트의 최종 만료 시각을 세션과 쿠키에 반영한다.
      jdbc.update("UPDATE guest SET expires_at = expires_at + INTERVAL '7 days' WHERE guest_id = ?",
          guest.guestId());
    });
    var other = storedSession(otherHash);

    var otherDevice = new GuestSession(guest.guestId(), guest.nickname(), new Cookie(COOKIE_NAME, otherToken));
    revisit(otherDevice, IPV4);
    revisit(otherDevice, IPV4);

    assertThat(storedSession(otherHash)).containsEntry("id", other.get("id"))
        .containsEntry("created_at", other.get("created_at"))
        .containsEntry("expires_at", Timestamp.from(expiresAt(guest.guestId())));
    assertThat(expiresAt(guest.guestId())).isAfter(((Timestamp) issued.get("expires_at")).toInstant());
    assertThat(storedSession(tokenHash)).isEqualTo(issued);
  }

  @Test
  @DisplayName("기존 게스트 해시가 유효해도 세션 행이 없으면 HTTP 재방문을 거부한다")
  void rejectsMissingSessionWithoutFallingBackToLegacyHash() throws Exception {
    GuestSession guest = signUp("구버전 세션", IPV4);
    String tokenHash = tokenHash(guest);
    new TransactionTemplate(transactionManager).executeWithoutResult(ignored -> {
      jdbc.update("UPDATE guest SET auth_token_hash = ? WHERE guest_id = ?", tokenHash, guest.guestId());
      assertThat(jdbc.update("DELETE FROM guest_session WHERE token_hash = ?", tokenHash)).isEqualTo(1);
    });
    assertThat(jdbc.queryForList("SELECT id FROM guest_session WHERE token_hash = ?", Long.class, tokenHash))
        .isEmpty();

    mvc.perform(revisitRequest(guest, IPV4))
        .andExpect(status().isUnauthorized())
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    assertThat(jdbc.queryForList("SELECT id FROM guest_session WHERE token_hash = ?", Long.class, tokenHash))
        .isEmpty();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  @DisplayName("만료·폐기된 세션은 401을 반환하며 세션 기한을 갱신하지 않는다")
  void rejectsExpiredOrRevokedSession(boolean revoked) throws Exception {
    GuestSession guest = signUp(revoked ? "폐기 세션" : "만료 세션", IPV4);
    String tokenHash = tokenHash(guest);
    new TransactionTemplate(transactionManager).executeWithoutResult(ignored -> {
      if (revoked) {
        jdbc.update("UPDATE guest_session SET revoked_at = CURRENT_TIMESTAMP WHERE token_hash = ?", tokenHash);
      } else {
        jdbc.update("""
            UPDATE guest_session
            SET created_at = CURRENT_TIMESTAMP - INTERVAL '1 day', expires_at = CURRENT_TIMESTAMP
            WHERE token_hash = ?
            """, tokenHash);
      }
    });
    var before = storedSession(tokenHash);
    Instant guestExpiry = expiresAt(guest.guestId());

    mvc.perform(revisitRequest(guest, IPV4))
        .andExpect(status().isUnauthorized())
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));

    assertThat(storedSession(tokenHash)).isEqualTo(before);
    assertThat(expiresAt(guest.guestId())).isEqualTo(guestExpiry);
  }

  @Test
  @DisplayName("가입 세션 저장에 실패하면 게스트와 초기 설정을 롤백하고 쿠키를 발급하지 않는다")
  void signupRollsBackWhenSessionInsertFails() throws Exception {
    String nickname = "세션 저장 실패";
    Long settingsBefore = jdbc.queryForObject("SELECT count(*) FROM guest_setting", Long.class);
    var transaction = new TransactionTemplate(transactionManager);
    transaction.executeWithoutResult(ignored ->
        jdbc.execute("ALTER TABLE guest_session ADD CONSTRAINT reject_test_session CHECK (false) NOT VALID"));
    try {
      mvc.perform(signupRequest(nickname, IPV4))
          .andExpect(status().isInternalServerError())
          .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    } finally {
      transaction.executeWithoutResult(ignored ->
          jdbc.execute("ALTER TABLE guest_session DROP CONSTRAINT reject_test_session"));
    }
    assertThat(jdbc.queryForObject("SELECT count(*) FROM guest WHERE nickname = ?", Long.class, nickname))
        .isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM guest_setting", Long.class)).isEqualTo(settingsBefore);
  }

  @Test
  @DisplayName("가입 IP는 커밋 후 큐에 등록되고 롤백한 가입은 등록되지 않는다")
  void queuesSignupIpOnlyAfterCommit() throws Exception {
    var transaction = new TransactionTemplate(transactionManager);
    String committedNickname = "커밋한 가입";
    var queuedBeforeCommit = new AtomicInteger(-1);

    try (var paused = pauseIpWriter()) {
      withRequestAddress(IPV4, () -> transaction.executeWithoutResult(status -> {
        guestService.guestSignUp(new GuestSignUpRequest("롤백한 가입", null, null));
        entityManager.flush();
        assertThat(ipExecutor.getQueueSize()).isZero();
        status.setRollbackOnly();
      }));
      assertThat(ipExecutor.getQueueSize()).isZero();
      assertThat(jdbc.queryForObject("SELECT count(*) FROM guest WHERE nickname = ?", Long.class,
          "롤백한 가입")).isZero();

      withRequestAddress(IPV4, () -> transaction.executeWithoutResult(ignored -> {
        guestService.guestSignUp(new GuestSignUpRequest(committedNickname, null, null));
        // 가입 행의 INSERT를 먼저 실행해도 IP 저장은 커밋을 기다린다.
        entityManager.flush();
        assertThat(ipExecutor.getQueueSize()).isZero();
        assertThat(storedIps(guestIdOf(committedNickname))).isEmpty();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
          @Override
          public void beforeCompletion() {
            queuedBeforeCommit.set(ipExecutor.getQueueSize());
          }
        });
      }));
      assertThat(queuedBeforeCommit.get()).isZero();
      assertThat(ipExecutor.getQueueSize()).isEqualTo(1);
    }

    awaitIpWrites();
    long guestId = guestIdOf(committedNickname);
    assertThat(storedIps(guestId)).containsExactly(new StoredIp(IPV4, lastSeenAt(guestId)));
  }

  @Test
  @DisplayName("직접 가입·재방문은 X-Forwarded-For와 관계없이 연결 상대의 IP를 저장한다")
  void storesRemoteAddressOnDirectSignupAndRevisit() throws Exception {
    var guest = signUp("직접 접속", IPV4, "203.0.113.20");
    awaitIpWrites();
    assertThat(storedIps(guest.guestId())).containsExactly(new StoredIp(IPV4, lastSeenAt(guest.guestId())));

    revisit(guest, IPV6, "203.0.113.21, " + TRUSTED_IPV4_PROXY);
    awaitIpWrites();
    assertThat(storedIps(guest.guestId())).containsExactly(new StoredIp(IPV6, lastSeenAt(guest.guestId())));
  }

  @Test
  @DisplayName("허용 프록시 경유 시 여러 전달 헤더를 오른쪽부터 검사해 첫 미등록 IP를 저장한다")
  void storesFirstUntrustedAddressFromForwardedFor() throws Exception {
    // 가입 주소는 마지막 헤더에, 재방문 주소는 그 앞 헤더에 둔다.
    var guest = signUp("프록시 경유", TRUSTED_IPV4_PROXY, "203.0.113.20", IPV4 + ", " + TRUSTED_IPV6_PROXY);
    awaitIpWrites();
    assertThat(storedIps(guest.guestId())).containsExactly(new StoredIp(IPV4, lastSeenAt(guest.guestId())));

    revisit(guest, TRUSTED_IPV6_PROXY, "203.0.113.21, " + IPV6, TRUSTED_IPV4_PROXY);
    awaitIpWrites();
    assertThat(storedIps(guest.guestId())).containsExactly(new StoredIp(IPV6, lastSeenAt(guest.guestId())));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(delimiter = '|', value = {
      "헤더 없음 |",
      "빈 헤더 | ''",
      "잘못된 헤더 | 203.0.113.20, unknown, " + TRUSTED_IPV6_PROXY,
      "프록시만 있음 | " + TRUSTED_IPV6_PROXY
  })
  @DisplayName("프록시 경유 시 클라이언트 IP를 판정할 수 없어도 가입·재방문과 쿠키 발급은 성공한다")
  void skipsIpStorageWhenProxyHeaderDoesNotIdentifyClient(String nickname, String forwardedFor)
      throws Exception {
    var returningGuest = signUp("재방문 " + nickname, IPV4);
    awaitIpWrites();
    StoredIp previousIp = new StoredIp(IPV4, lastSeenAt(returningGuest.guestId()));
    assertThat(storedIps(returningGuest.guestId())).containsExactly(previousIp);
    String[] headers = forwardedFor == null ? new String[0] : new String[] {forwardedFor};

    try (var paused = pauseIpWriter()) {
      var newGuest = signUp(nickname, TRUSTED_IPV4_PROXY, headers);
      revisit(returningGuest, TRUSTED_IPV4_PROXY, headers);

      // 두 요청을 처리한 뒤에도 IP 저장 작업이 등록되지 않아야 한다.
      assertThat(ipExecutor.getQueueSize()).isZero();
      assertThat(storedIps(newGuest.guestId())).isEmpty();
      assertThat(storedIps(returningGuest.guestId())).containsExactly(previousIp);
      assertThat(lastSeenAt(returningGuest.guestId())).isAfter(previousIp.collectedAt());
    }
  }

  @Test
  @DisplayName("같은 날 재방문으로 IP를 갱신한 뒤 늦게 처리한 이전 IP를 건너뛴다")
  void refreshesIpOnSameDayAndIgnoresOlderVisit() throws Exception {
    LocalDateTime signupTime = LocalDate.now(SEOUL).minusDays(1).atTime(12, 0)
        .atZone(SEOUL).withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
    LocalDateTime revisitTime = signupTime.plusMinutes(1);
    GuestSession guest;
    StoredIp firstIp;
    try (var time = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
      time.when(LocalDateTime::now).thenReturn(signupTime);
      guest = signUp("같은 날 방문", IPV4);
      awaitIpWrites();
      firstIp = new StoredIp(IPV4, lastSeenAt(guest.guestId()));
      assertThat(storedIps(guest.guestId())).containsExactly(firstIp);

      time.when(LocalDateTime::now).thenReturn(revisitTime);
      revisit(guest, IPV6);
    }

    awaitIpWrites();
    StoredIp latestIp = new StoredIp(IPV6, lastSeenAt(guest.guestId()));
    assertThat(latestIp.collectedAt()).isAfter(firstIp.collectedAt());
    assertThat(storedIps(guest.guestId())).containsExactly(latestIp);

    double failedBefore = dropped("save_failed");
    try (var paused = pauseIpWriter()) {
      // 새 IP의 저장이 끝난 뒤 먼저 수집한 접속을 작업 큐에 넣는다.
      withRequestAddress(IPV4, () -> new TransactionTemplate(transactionManager)
          .executeWithoutResult(ignored ->
              events.publishEvent(new GuestVisitRecorded(guest.guestId(), firstIp.collectedAt()))));
      assertThat(ipExecutor.getQueueSize()).isEqualTo(1);
    }

    awaitIpWrites();
    assertThat(storedIps(guest.guestId())).containsExactly(latestIp);
    assertThat(dropped("save_failed")).isEqualTo(failedBefore);
  }

  @Test
  @DisplayName("재방문이 커밋된 뒤 대기 중에 삭제된 게스트의 IP를 다시 저장하지 않는다")
  void skipsQueuedRevisitAfterGuestDeletion() throws Exception {
    var guest = signUp("삭제할 게스트", IPV4);
    awaitIpWrites();
    assertThat(storedIps(guest.guestId())).containsExactly(new StoredIp(IPV4, lastSeenAt(guest.guestId())));
    double failedBefore = dropped("save_failed");

    try (var paused = pauseIpWriter()) {
      withRequestAddress(IPV6, () -> new TransactionTemplate(transactionManager)
          .executeWithoutResult(ignored -> {
            guestService.getMeAndRenewVisit(guest.guestId(), guest.cookie().getValue());
            assertThat(ipExecutor.getQueueSize()).isZero();
          }));
      assertThat(ipExecutor.getQueueSize()).isEqualTo(1);

      mvc.perform(delete(ME_PATH).secure(true).cookie(guest.cookie()))
          .andExpect(status().isNoContent())
          .andExpect(cookie().maxAge(COOKIE_NAME, 0));
      assertThat(storedIps(guest.guestId())).isEmpty();
    }

    awaitIpWrites();
    assertThat(storedIps(guest.guestId())).isEmpty();
    assertThat(dropped("save_failed")).isEqualTo(failedBefore);
  }

  @Test
  @DisplayName("IP 대기열이 가득 차도 가입과 재방문 응답 및 쿠키는 정상이다")
  void preservesResponsesAndCookiesWhenQueueIsFull() throws Exception {
    double rejectedBefore = dropped("queue_rejected");
    try (var paused = pauseIpWriter()) {
      int remainingCapacity = ipExecutor.getThreadPoolExecutor().getQueue().remainingCapacity();
      assertThat(remainingCapacity).isPositive();
      for (int i = 0; i < remainingCapacity; i++) {
        ipExecutor.execute(() -> {});
      }
      assertThat(ipExecutor.getThreadPoolExecutor().getQueue().remainingCapacity()).isZero();

      var guest = signUp("큐 포화 가입", IPV4);
      Instant beforeRevisit = lastSeenAt(guest.guestId());
      revisit(guest, IPV6);

      assertThat(lastSeenAt(guest.guestId())).isAfter(beforeRevisit);
      assertThat(storedIps(guest.guestId())).isEmpty();
      assertThat(dropped("queue_rejected")).isEqualTo(rejectedBefore + 2);
    }
  }

  @Test
  @DisplayName("PostgreSQL이 IP 저장을 거부해도 가입과 재방문 응답 및 쿠키는 정상이다")
  void preservesResponsesAndCookiesWhenIpSaveFails() throws Exception {
    var existingGuest = signUp("저장 실패 방문", IPV4);
    awaitIpWrites();
    Instant beforeRevisit = lastSeenAt(existingGuest.guestId());
    StoredIp previousIp = new StoredIp(IPV4, beforeRevisit);
    assertThat(storedIps(existingGuest.guestId())).containsExactly(previousIp);
    double failedBefore = dropped("save_failed");
    var transaction = new TransactionTemplate(transactionManager);

    // 유효한 IP 중 하나를 실제 PostgreSQL 저장 단계에서 거부한다.
    String rejectedIp = "203.0.113.17";
    transaction.executeWithoutResult(ignored -> jdbc.execute("""
        ALTER TABLE guest_last_access_ip ADD CONSTRAINT reject_test_access_ip
        CHECK (ip_address <> INET '203.0.113.17')
        """));
    try {
      var newGuest = signUp("저장 실패 가입", rejectedIp);
      revisit(existingGuest, rejectedIp);
      awaitIpWrites();

      assertThat(dropped("save_failed")).isEqualTo(failedBefore + 2);
      assertThat(storedIps(newGuest.guestId())).isEmpty();
      assertThat(storedIps(existingGuest.guestId())).containsExactly(previousIp);
      assertThat(lastSeenAt(existingGuest.guestId())).isAfter(beforeRevisit);
    } finally {
      transaction.executeWithoutResult(ignored -> jdbc.execute(
          "ALTER TABLE guest_last_access_ip DROP CONSTRAINT reject_test_access_ip"));
    }
  }

  @Test
  @DisplayName("30일이 된 IP부터 삭제하고 보관 기한이 연장된 게스트와 설정은 유지한다")
  void deletesExpiredIpsIndependentlyOfGuestRetention() throws Exception {
    var justBeforeExpiry = signUp("IP 만료 직전", IPV4);
    var exactlyExpired = signUp("IP 만료 경계", IPV6);
    var extendedGuest = signUp("IP 보관 연장", IPV4);
    awaitIpWrites();

    LocalDateTime extendedExpiry = LocalDateTime.ofInstant(expiresAt(extendedGuest.guestId()),
        ZoneId.systemDefault()).plusDays(15);
    retentionService.extendRetention(1L, OperatorRole.ADMIN, extendedGuest.guestId(),
        extendedExpiry, "IP 만료 정리 검증");
    assertThat(expiresAt(extendedGuest.guestId()))
        .isEqualTo(extendedExpiry.atZone(ZoneId.systemDefault()).toInstant());
    var guestBeforeCleanup = jdbc.queryForMap("SELECT * FROM guest WHERE guest_id = ?",
        extendedGuest.guestId());
    var settingsBeforeCleanup = jdbc.queryForMap("SELECT * FROM guest_setting WHERE guest_id = ?",
        extendedGuest.guestId());

    // PostgreSQL에 저장할 수 있는 가장 작은 시각 단위로 30일 경계 양쪽을 준비한다.
    Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
    Instant cutoff = now.minus(Duration.ofDays(30));
    Instant justBefore = cutoff.plus(1, ChronoUnit.MICROS);
    Instant alreadyExpired = cutoff.minus(1, ChronoUnit.MICROS);
    new TransactionTemplate(transactionManager).executeWithoutResult(ignored -> {
      setIpCollectedAt(justBeforeExpiry.guestId(), justBefore);
      setIpCollectedAt(exactlyExpired.guestId(), cutoff);
      setIpCollectedAt(extendedGuest.guestId(), alreadyExpired);
    });

    new GuestAccessIpCleanupScheduler(lastAccessIps, Clock.fixed(now, ZoneOffset.UTC))
        .deleteExpiredIps();

    assertThat(storedIps(justBeforeExpiry.guestId())).containsExactly(new StoredIp(IPV4, justBefore));
    assertThat(storedIps(exactlyExpired.guestId())).isEmpty();
    assertThat(storedIps(extendedGuest.guestId())).isEmpty();
    assertThat(jdbc.queryForMap("SELECT * FROM guest WHERE guest_id = ?", extendedGuest.guestId()))
        .isEqualTo(guestBeforeCleanup);
    assertThat(jdbc.queryForMap("SELECT * FROM guest_setting WHERE guest_id = ?", extendedGuest.guestId()))
        .isEqualTo(settingsBeforeCleanup);
  }

  @Test
  @DisplayName("관리자 상세는 IPv4와 IPv6를 마스킹하고 수집 시각을 반환한다")
  void showsMaskedIpv4AndIpv6InAdminGuestDetail() throws Exception {
    String ipv6Address = "2001:db8:abcd:1234::5678";
    var ipv4Guest = signUp("IPv4 상세", IPV4);
    var ipv6Guest = signUp("IPv6 상세", ipv6Address);
    awaitIpWrites();
    var admin = loginAsAdministrator();

    assertMaskedIp(admin, ipv4Guest, IPV4, "192.0.2.0/24", lastSeenAt(ipv4Guest.guestId()));
    assertMaskedIp(admin, ipv6Guest, ipv6Address, "2001:db8:abcd::/48", lastSeenAt(ipv6Guest.guestId()));
  }

  @Test
  @DisplayName("관리자 상세에서 기록이 없거나 30일 이상 지난 IP는 null을 반환한다")
  void hidesMissingAndExpiredIpsInAdminGuestDetail() throws Exception {
    var withoutIp = signUp("IP 기록 없음", "");
    var justBeforeExpiry = signUp("IP 표시 경계", IPV4);
    var exactlyExpired = signUp("IP 조회 경계", IPV4);
    var alreadyExpired = signUp("IP 조회 만료", IPV6);
    awaitIpWrites();
    var admin = loginAsAdministrator();

    // 만료 정리 배치를 끈 상태에서 조회 시계와 수집 시각을 마이크로초 단위로 맞춘다.
    Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
    Instant cutoff = now.minus(Duration.ofDays(30));
    Instant justBefore = cutoff.plus(1, ChronoUnit.MICROS);
    new TransactionTemplate(transactionManager).executeWithoutResult(ignored -> {
      setIpCollectedAt(justBeforeExpiry.guestId(), justBefore);
      setIpCollectedAt(exactlyExpired.guestId(), cutoff);
      setIpCollectedAt(alreadyExpired.guestId(), cutoff.minus(1, ChronoUnit.MICROS));
    });
    doReturn(now).when(clock).instant();

    assertThat(storedIps(withoutIp.guestId())).isEmpty();
    assertNullIp(admin, withoutIp);
    assertMaskedIp(admin, justBeforeExpiry, IPV4, "192.0.2.0/24", justBefore);
    assertNullIp(admin, exactlyExpired);
    assertNullIp(admin, alreadyExpired);
    assertThat(storedIps(exactlyExpired.guestId())).containsExactly(new StoredIp(IPV4, cutoff));
    assertThat(storedIps(alreadyExpired.guestId())).hasSize(1);
  }

  @Test
  @DisplayName("원본 IP 열람은 관리자 세션과 유효한 CSRF, 공백이 아닌 사유를 요구한다")
  void requiresAdministratorCsrfAndReasonToRevealIp() throws Exception {
    var guest = signUp("원본 IP 권한", IPV4);
    awaitIpWrites();
    long guestId = guest.guestId();

    // CSRF가 유효해도 로그인하지 않았거나 매니저로 로그인하면 원본을 열람할 수 없다.
    var anonymous = new MockHttpSession();
    var anonymousCsrf = getOperatorCsrf(anonymous);
    mvc.perform(revealIpRequest(anonymous, guestId).header(anonymousCsrf.name(), anonymousCsrf.token()))
        .andExpect(status().isUnauthorized());

    var manager = loginAsManager(guestId, "access-ip-test-manager");
    var managerCsrf = getOperatorCsrf(manager);
    mvc.perform(revealIpRequest(manager, guestId).header(managerCsrf.name(), managerCsrf.token()))
        .andExpect(status().isForbidden());

    var admin = loginAsAdministrator();
    var adminCsrf = getOperatorCsrf(admin);
    mvc.perform(revealIpRequest(admin, guestId)).andExpect(status().isForbidden());
    mvc.perform(revealIpRequest(admin, guestId).header(adminCsrf.name(), managerCsrf.token()))
        .andExpect(status().isForbidden());

    for (String invalidBody : List.of("{}", "{\"reason\":null}", "{\"reason\":\"   \"}")) {
      mvc.perform(revealIpRequest(admin, guestId).header(adminCsrf.name(), adminCsrf.token())
              .content(invalidBody))
          .andExpect(status().isBadRequest());
    }
    assertThat(revealAuditCount(guestId)).isZero();
  }

  @Test
  @DisplayName("IPv4·IPv6 원본 응답과 V18 감사 이력을 확인한다")
  void revealsIpv4AndIpv6AndRecordsOnlyAuditFields() throws Exception {
    var ipv4Guest = signUp("IPv4 원본", IPV4);
    var ipv6Guest = signUp("IPv6 원본", IPV6);
    awaitIpWrites();
    var admin = loginAsAdministrator();
    var csrf = getOperatorCsrf(admin);
    long operatorId = jdbc.queryForObject("SELECT id FROM operator_account WHERE login_id = ?",
        Long.class, ADMIN_LOGIN_ID);
    Instant viewedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    doReturn(viewedAt).when(clock).instant();

    assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '18'",
        Boolean.class)).isTrue();

    assertRevealedIp(admin, csrf, ipv4Guest.guestId(), IPV4, lastSeenAt(ipv4Guest.guestId()));
    assertRevealAudit(operatorId, ipv4Guest.guestId(), viewedAt);
    assertRevealedIp(admin, csrf, ipv6Guest.guestId(), IPV6, lastSeenAt(ipv6Guest.guestId()));
    assertRevealAudit(operatorId, ipv6Guest.guestId(), viewedAt);
  }

  @Test
  @DisplayName("재방문 뒤 최신 IP만 조회되고 게스트 삭제 뒤 원본 열람은 감사 이력을 추가하지 않는다")
  void readsLatestIpAndRejectsRevealAfterDeletionWithoutNewAudit() throws Exception {
    var guest = signUp("IP 갱신 재조회", IPV4);
    long guestId = guest.guestId();
    awaitIpWrites();
    Instant firstCollectedAt = lastSeenAt(guestId);
    var admin = loginAsAdministrator();
    var csrf = getOperatorCsrf(admin);
    assertMaskedIp(admin, guest, IPV4, "192.0.2.0/24", firstCollectedAt);

    revisit(guest, IPV6);
    awaitIpWrites();

    // 같은 게스트를 다시 조회하면 마스킹과 원본 모두 재방문에서 수집한 한 건을 반환한다.
    Instant latestCollectedAt = lastSeenAt(guestId);
    assertThat(latestCollectedAt).isAfter(firstCollectedAt);
    assertThat(storedIps(guestId)).containsExactly(new StoredIp(IPV6, latestCollectedAt));
    assertMaskedIp(admin, guest, IPV6, "2001:db8::/48", latestCollectedAt);
    assertRevealedIp(admin, csrf, guestId, IPV6, latestCollectedAt);
    assertThat(revealAuditCount(guestId)).isEqualTo(1L);

    mvc.perform(delete(ME_PATH).secure(true).cookie(guest.cookie()))
        .andExpect(status().isNoContent());
    assertThat(storedIps(guestId)).isEmpty();
    assertThat(revealAuditCount(guestId)).isEqualTo(1L);

    // 삭제 후에도 같은 관리자 세션과 유효한 CSRF로 열람을 시도한다.
    var rejected = mvc.perform(revealIpRequest(admin, guestId).header(csrf.name(), csrf.token()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.data.ipAddress").doesNotExist())
        .andReturn().getResponse();
    assertThat(rejected.getContentAsString()).doesNotContain(IPV4, IPV6);
    assertThat(revealAuditCount(guestId)).isEqualTo(1L);
  }

  @Test
  @DisplayName("원본 IP는 수집 후 30일 직전까지 열람할 수 있고 만료 시점부터 거부된다")
  void revealsOnlyIpsCollectedLessThanThirtyDaysAgo() throws Exception {
    var withoutIp = signUp("원본 IP 없음", "");
    var justBeforeExpiry = signUp("원본 열람 직전", IPV4);
    var exactlyExpired = signUp("원본 열람 경계", IPV4);
    var alreadyExpired = signUp("원본 열람 만료", IPV6);
    awaitIpWrites();
    var admin = loginAsAdministrator();
    var csrf = getOperatorCsrf(admin);

    Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
    Instant cutoff = now.minus(Duration.ofDays(30));
    Instant justBefore = cutoff.plus(1, ChronoUnit.MICROS);
    new TransactionTemplate(transactionManager).executeWithoutResult(ignored -> {
      setIpCollectedAt(justBeforeExpiry.guestId(), justBefore);
      setIpCollectedAt(exactlyExpired.guestId(), cutoff);
      setIpCollectedAt(alreadyExpired.guestId(), cutoff.minus(1, ChronoUnit.MICROS));
    });
    doReturn(now).when(clock).instant();

    assertRevealedIp(admin, csrf, justBeforeExpiry.guestId(), IPV4, justBefore);
    assertThat(revealAuditCount(justBeforeExpiry.guestId())).isEqualTo(1L);
    for (var guest : List.of(withoutIp, exactlyExpired, alreadyExpired)) {
      mvc.perform(revealIpRequest(admin, guest.guestId()).header(csrf.name(), csrf.token()))
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.data.ipAddress").doesNotExist());
      assertThat(revealAuditCount(guest.guestId())).isZero();
    }
    assertThat(storedIps(exactlyExpired.guestId())).containsExactly(new StoredIp(IPV4, cutoff));
    assertThat(storedIps(alreadyExpired.guestId())).hasSize(1);
  }

  @Test
  @DisplayName("감사 이력 커밋에 실패하면 오류 응답에 원본 IP가 포함되지 않는다")
  void doesNotExposeIpWhenAuditCommitFails() throws Exception {
    var guest = signUp("감사 저장 실패", IPV4);
    awaitIpWrites();
    var admin = loginAsAdministrator();
    var csrf = getOperatorCsrf(admin);
    var storedIp = new StoredIp(IPV4, lastSeenAt(guest.guestId()));
    assertThat(storedIps(guest.guestId())).containsExactly(storedIp);

    var transaction = new TransactionTemplate(transactionManager);
    transaction.executeWithoutResult(ignored -> {
      jdbc.execute("CREATE TABLE ip_reveal_audit_test_guest (guest_id BIGINT PRIMARY KEY)");
      // 실제 INSERT는 허용하고 비어 있는 참조 테이블로 커밋 시점에만 실패하게 한다.
      jdbc.execute("""
          ALTER TABLE guest_ip_reveal_audit ADD CONSTRAINT reject_test_ip_reveal_audit
          FOREIGN KEY (guest_id) REFERENCES ip_reveal_audit_test_guest (guest_id)
          DEFERRABLE INITIALLY DEFERRED NOT VALID
          """);
    });
    try {
      var result = mvc.perform(revealIpRequest(admin, guest.guestId()).header(csrf.name(), csrf.token()))
          .andExpect(status().isInternalServerError())
          .andExpect(jsonPath("$.data.ipAddress").doesNotExist())
          .andReturn();

      assertThat(result.getResolvedException()).rootCause().isInstanceOfSatisfying(SQLException.class,
          failure -> assertThat(failure.getSQLState()).isEqualTo("23503"));
      assertThat(result.getResponse().getContentAsString()).doesNotContain(IPV4);
      assertThat(revealAuditCount(guest.guestId())).isZero();
      assertThat(storedIps(guest.guestId())).containsExactly(storedIp);
    } finally {
      transaction.executeWithoutResult(ignored -> {
        jdbc.execute("ALTER TABLE guest_ip_reveal_audit DROP CONSTRAINT reject_test_ip_reveal_audit");
        jdbc.execute("DROP TABLE ip_reveal_audit_test_guest");
      });
    }
  }

  @Test
  @DisplayName("IP 차단 이력 조회는 관리자에게만 허용한다")
  void requiresAdministratorToReadIpBlockHistory() throws Exception {
    var guest = signUp("차단 이력 매니저", IPV4);
    var manager = loginAsManager(guest.guestId(), "ip-block-history-manager");

    mvc.perform(get(IP_BLOCK_HISTORY_PATH).secure(true)).andExpect(status().isUnauthorized());
    mvc.perform(get(IP_BLOCK_HISTORY_PATH).secure(true).session(manager)).andExpect(status().isForbidden());
    mvc.perform(get(IP_BLOCK_HISTORY_PATH).secure(true).session(loginAsAdministrator()))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(jsonPath("$.data.page").value(0))
        .andExpect(jsonPath("$.data.size").value(20));
  }

  @Test
  @DisplayName("IP 차단·해제는 관리자 세션과 일치하는 CSRF 토큰을 요구한다")
  void requiresAdministratorAndCsrfForIpBlockChanges() throws Exception {
    var anonymous = new MockHttpSession();
    var anonymousCsrf = getOperatorCsrf(anonymous);
    var guest = signUp("차단 권한 매니저", IPV4);
    var manager = loginAsManager(guest.guestId(), "ip-block-action-manager");
    var managerCsrf = getOperatorCsrf(manager);
    var admin = loginAsAdministrator();
    var adminCsrf = getOperatorCsrf(admin);
    long blockId = blockIp(admin, adminCsrf, IPV6, "차단 해제 권한 확인", 60L);

    var requests = Map.of(
        ADMIN_IP_BLOCKS_PATH, objectMapper.writeValueAsString(Map.of("ipAddress", IPV4, "reason", "차단 요청")),
        ipBlockReleasePath(blockId), objectMapper.writeValueAsString(Map.of("reason", "해제 요청")));
    for (var request : requests.entrySet()) {
      String path = request.getKey();
      String body = request.getValue();
      // 먼저 유효한 CSRF로 역할을 검증한 뒤 관리자 세션의 CSRF 누락·불일치를 확인한다.
      mvc.perform(ipBlockRequest(anonymous, path).content(body).header(anonymousCsrf.name(), anonymousCsrf.token()))
          .andExpect(status().isUnauthorized());
      mvc.perform(ipBlockRequest(manager, path).content(body).header(managerCsrf.name(), managerCsrf.token()))
          .andExpect(status().isForbidden());
      mvc.perform(ipBlockRequest(admin, path).content(body)).andExpect(status().isForbidden());
      mvc.perform(ipBlockRequest(admin, path).content(body).header(adminCsrf.name(), managerCsrf.token()))
          .andExpect(status().isForbidden());
    }

    assertOnlyUnreleasedIpBlock(blockId);
  }

  @Test
  @DisplayName("IP 차단·해제 사유를 생략하거나 null·공백으로 보내면 400을 반환한다")
  void requiresReasonForIpBlockChanges() throws Exception {
    var admin = loginAsAdministrator();
    var csrf = getOperatorCsrf(admin);
    long blockId = blockIp(admin, csrf, IPV6, "차단 해제 사유 확인", 60L);

    for (String invalidReasonBody : List.of("{}", "{\"reason\":null}", "{\"reason\":\"   \"}")) {
      var blockBody = (ObjectNode) objectMapper.readTree(invalidReasonBody);
      blockBody.put("ipAddress", IPV4);
      mvc.perform(ipBlockRequest(admin, ADMIN_IP_BLOCKS_PATH).header(csrf.name(), csrf.token())
              .content(objectMapper.writeValueAsString(blockBody)))
          .andExpect(status().isBadRequest());
      mvc.perform(ipBlockRequest(admin, ipBlockReleasePath(blockId)).header(csrf.name(), csrf.token())
              .content(invalidReasonBody))
          .andExpect(status().isBadRequest());
    }

    assertOnlyUnreleasedIpBlock(blockId);
  }

  @Test
  @DisplayName("IP 차단 기간을 생략하면 시작 시각부터 1시간 뒤를 만료 시각으로 저장한다")
  void defaultsIpBlockDurationToOneHour() throws Exception {
    var admin = loginAsAdministrator();
    var csrf = getOperatorCsrf(admin);
    Instant startedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    Instant expiresAt = startedAt.plus(Duration.ofHours(1));
    doReturn(startedAt).when(clock).instant();

    var response = mvc.perform(ipBlockRequest(admin, ADMIN_IP_BLOCKS_PATH).header(csrf.name(), csrf.token())
            .content(objectMapper.writeValueAsString(Map.of("ipAddress", IPV4, "reason", "기본 기간 확인"))))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.data.startedAt").value(startedAt.toString()))
        .andExpect(jsonPath("$.data.expiresAt").value(expiresAt.toString()))
        .andReturn().getResponse();

    long blockId = objectMapper.readTree(response.getContentAsString()).path("data").path("blockId").asLong();
    assertOnlyUnreleasedIpBlock(blockId);
    assertThat(jdbc.queryForObject("SELECT expires_at FROM ip_block WHERE id = ?", OffsetDateTime.class,
        blockId).toInstant()).isEqualTo(expiresAt);
  }

  @ParameterizedTest(name = "차단 기간 {0}분 거부")
  @ValueSource(strings = {"0", "-1", "1.5", "9223372036854775807", "9223372036854775808"})
  void rejectsInvalidIpBlockDuration(String minutes) throws Exception {
    var admin = loginAsAdministrator();
    var csrf = getOperatorCsrf(admin);

    // long에 들어가는 DB 만료 범위 초과 값과 long 범위 자체를 넘는 값도 확인한다.
    mvc.perform(ipBlockRequest(admin, ADMIN_IP_BLOCKS_PATH).header(csrf.name(), csrf.token())
            .content(objectMapper.writeValueAsString(Map.of(
                "ipAddress", IPV4, "reason", "차단 기간 검증", "durationMinutes", new BigDecimal(minutes)))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value(ErrorCode.INVALID_IP_BLOCK_DURATION.getMessage()));

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ip_block", Long.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ip_block_audit", Long.class)).isZero();
  }

  @Test
  @DisplayName("IP 차단·해제 감사 저장이 커밋 시 실패하면 두 조치 모두 롤백된다")
  void rollsBackIpBlockAndReleaseWhenAuditCommitFails() throws Exception {
    var guest = signUp("차단 감사 롤백", IPV4);
    var admin = loginAsAdministrator();
    var csrf = getOperatorCsrf(admin);
    Instant startedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    Instant expiresAt = startedAt.plus(Duration.ofHours(1));
    doReturn(startedAt).when(clock).instant();
    long blockId = blockIp(admin, csrf, IPV6, "해제 롤백 대상", 60L);
    doReturn(startedAt.plus(Duration.ofMinutes(5))).when(clock).instant();

    var transaction = new TransactionTemplate(transactionManager);
    transaction.executeWithoutResult(ignored -> {
      jdbc.execute("CREATE TABLE ip_block_audit_test_rule (ip_block_id BIGINT PRIMARY KEY)");
      // 새 감사 행은 INSERT 이후 DB 커밋 시점에 외래 키 검증을 받는다.
      jdbc.execute("""
          ALTER TABLE ip_block_audit ADD CONSTRAINT reject_test_ip_block_audit
          FOREIGN KEY (ip_block_id) REFERENCES ip_block_audit_test_rule (ip_block_id)
          DEFERRABLE INITIALLY DEFERRED NOT VALID
          """);
    });
    try {
      assertIpBlockAuditCommitRejected(ipBlockRequest(admin, ADMIN_IP_BLOCKS_PATH).header(csrf.name(), csrf.token())
          .content(objectMapper.writeValueAsString(Map.of("ipAddress", IPV4, "reason", "실패할 차단"))));
      assertOnlyUnreleasedIpBlock(blockId);
      mvc.perform(get(TIMER_PATH).secure(true).with(remoteAddress(IPV4)).cookie(guest.cookie()))
          .andExpect(status().isOk());

      assertIpBlockAuditCommitRejected(releaseIpRequest(admin, csrf, blockId, "실패할 해제"));
      assertOnlyUnreleasedIpBlock(blockId);
      assertIpBlocked(get(TIMER_PATH).secure(true).with(remoteAddress(IPV6)).cookie(guest.cookie()), expiresAt);
    } finally {
      transaction.executeWithoutResult(ignored -> {
        jdbc.execute("ALTER TABLE ip_block_audit DROP CONSTRAINT reject_test_ip_block_audit");
        jdbc.execute("DROP TABLE ip_block_audit_test_rule");
      });
    }
  }

  @Test
  @DisplayName("V20에서 3일 차단과 해제 감사 이력을 최신순으로 페이지 조회한다")
  void readsThreeDayBlockAndReleaseAuditsInHistoryPages() throws Exception {
    assertThat(jdbc.queryForObject("""
        SELECT success FROM flyway_schema_history WHERE version = '20'
        """, Boolean.class)).isTrue();
    var admin = loginAsAdministrator();
    var csrf = getOperatorCsrf(admin);
    long operatorId = jdbc.queryForObject("SELECT id FROM operator_account WHERE login_id = ?",
        Long.class, ADMIN_LOGIN_ID);
    Instant blockedAt = Instant.parse("2026-12-01T01:02:03.123456Z");
    Instant releasedAt = blockedAt.plus(Duration.ofMinutes(30));
    Instant expiresAt = blockedAt.plus(Duration.ofDays(3));
    String blockReason = "공개할 일 제목에 광고 반복";
    String releaseReason = "신고 재검토 후 해제";

    doReturn(blockedAt).when(clock).instant();
    long blockId = blockIp(admin, csrf, IPV4, blockReason, Duration.ofDays(3).toMinutes());

    doReturn(releasedAt).when(clock).instant();
    mvc.perform(releaseIpRequest(admin, csrf, blockId, releaseReason))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.releasedAt").value(releasedAt.toString()))
        .andExpect(jsonPath("$.data.expiresAt").value(expiresAt.toString()));

    // ID가 더 큰 조치의 처리 시각을 앞선 차단과 같게 두어 정렬 기준 두 가지를 검증한다.
    doReturn(blockedAt).when(clock).instant();
    long anotherBlockId = blockIp(admin, csrf, IPV6, "다른 주소 차단", 60L);

    mvc.perform(get(IP_BLOCK_HISTORY_PATH).secure(true).session(admin).param("page", "0").param("size", "2"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.page").value(0))
        .andExpect(jsonPath("$.data.size").value(2))
        .andExpect(jsonPath("$.data.totalElements").value(3))
        .andExpect(jsonPath("$.data.totalPages").value(2))
        .andExpect(jsonPath("$.data.audits.length()").value(2))
        .andExpect(jsonPath("$.data.audits[0].blockId").value(blockId))
        .andExpect(jsonPath("$.data.audits[0].actorOperatorId").value(operatorId))
        .andExpect(jsonPath("$.data.audits[0].actorRole").value(OperatorRole.ADMIN.name()))
        .andExpect(jsonPath("$.data.audits[0].action").value("RELEASE"))
        .andExpect(jsonPath("$.data.audits[0].reason").value(releaseReason))
        .andExpect(jsonPath("$.data.audits[0].createdAt").value(releasedAt.toString()))
        .andExpect(jsonPath("$.data.audits[0].previousBlocked").value(true))
        .andExpect(jsonPath("$.data.audits[0].newBlocked").value(false))
        .andExpect(jsonPath("$.data.audits[0].previousExpiresAt").value(expiresAt.toString()))
        .andExpect(jsonPath("$.data.audits[0].newExpiresAt").value(expiresAt.toString()))
        .andExpect(jsonPath("$.data.audits[1].blockId").value(anotherBlockId));

    mvc.perform(get(IP_BLOCK_HISTORY_PATH).secure(true).session(admin).param("page", "1").param("size", "2"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.page").value(1))
        .andExpect(jsonPath("$.data.size").value(2))
        .andExpect(jsonPath("$.data.totalElements").value(3))
        .andExpect(jsonPath("$.data.totalPages").value(2))
        .andExpect(jsonPath("$.data.audits.length()").value(1))
        .andExpect(jsonPath("$.data.audits[0].blockId").value(blockId))
        .andExpect(jsonPath("$.data.audits[0].actorOperatorId").value(operatorId))
        .andExpect(jsonPath("$.data.audits[0].actorRole").value(OperatorRole.ADMIN.name()))
        .andExpect(jsonPath("$.data.audits[0].action").value("BLOCK"))
        .andExpect(jsonPath("$.data.audits[0].reason").value(blockReason))
        .andExpect(jsonPath("$.data.audits[0].createdAt").value(blockedAt.toString()))
        .andExpect(jsonPath("$.data.audits[0].previousBlocked").value(false))
        .andExpect(jsonPath("$.data.audits[0].newBlocked").value(true))
        .andExpect(jsonPath("$.data.audits[0].previousExpiresAt").value(nullValue()))
        .andExpect(jsonPath("$.data.audits[0].newExpiresAt").value(expiresAt.toString()));
  }

  @Test
  @DisplayName("활성 차단 IP의 가입·재방문·타이머 조회는 사유와 만료 시각을 반환하고 DB와 쿠키를 변경하지 않는다")
  void blocksGuestHttpRequestsBeforeSignupOrAuthentication() throws Exception {
    var guest = signUp("차단 전 가입", IPV6);
    awaitIpWrites();
    Instant previousVisit = lastSeenAt(guest.guestId());
    Instant previousExpiration = expiresAt(guest.guestId());
    var previousIps = storedIps(guest.guestId());
    var admin = loginAsAdministrator();
    var csrf = getOperatorCsrf(admin);
    Instant blockedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    Instant expiresAt = blockedAt.plus(Duration.ofHours(1));
    doReturn(blockedAt).when(clock).instant();
    blockIp(admin, csrf, IPV4, "운영 내부 검토 사유", 60L);

    String blockedNickname = "차단된 가입";
    assertIpBlocked(signupRequest(blockedNickname, TRUSTED_IPV4_PROXY,
        "203.0.113.29, " + IPV4 + ", " + TRUSTED_IPV6_PROXY), expiresAt);
    assertIpBlocked(revisitRequest(guest, IPV4), expiresAt);
    assertIpBlocked(get(TIMER_PATH).secure(true).with(remoteAddress(IPV4)).cookie(guest.cookie()), expiresAt);
    // 유효하지 않은 쿠키를 보냈을 때도 인증 오류보다 IP 차단이 먼저 적용된다.
    assertIpBlocked(get(TIMER_PATH).secure(true).with(remoteAddress(IPV4))
        .cookie(new Cookie(COOKIE_NAME, "invalid-token")), expiresAt);

    awaitIpWrites();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM guest WHERE nickname = ?", Long.class,
        blockedNickname)).isZero();
    assertThat(lastSeenAt(guest.guestId())).isEqualTo(previousVisit);
    assertThat(expiresAt(guest.guestId())).isEqualTo(previousExpiration);
    assertThat(storedIps(guest.guestId())).isEqualTo(previousIps);
  }

  @Test
  @DisplayName("차단된 IP에서도 게스트 쿠키로 인증하면 본인 자료를 삭제할 수 있다")
  void allowsAuthenticatedSelfDeletionDuringIpBlock() throws Exception {
    var guest = signUp("차단 중 삭제", IPV4);
    awaitIpWrites();
    var admin = loginAsAdministrator();
    var csrf = getOperatorCsrf(admin);
    doReturn(Instant.now().truncatedTo(ChronoUnit.MICROS)).when(clock).instant();
    blockIp(admin, csrf, IPV4, "본인 삭제 예외 확인", 60L);

    mvc.perform(delete(ME_PATH).secure(true).with(remoteAddress(IPV4)))
        .andExpect(status().isUnauthorized())
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    assertThat(guestIdOf(guest.nickname())).isEqualTo(guest.guestId());

    mvc.perform(delete(ME_PATH).secure(true).with(remoteAddress(IPV4)).cookie(guest.cookie()))
        .andExpect(status().isNoContent())
        .andExpect(content().string(""))
        .andExpect(cookie().maxAge(COOKIE_NAME, 0));
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM guest WHERE guest_id = ?", Long.class,
        guest.guestId())).isZero();
    assertThat(storedIps(guest.guestId())).isEmpty();
  }

  @Test
  @DisplayName("IPv6 차단은 만료 직전까지 적용되고 정확히 만료 시각부터 접근을 허용한다")
  void allowsRequestsExactlyAtIpBlockExpiration() throws Exception {
    var guest = signUp("차단 만료 확인", IPV6);
    var admin = loginAsAdministrator();
    var csrf = getOperatorCsrf(admin);
    Instant blockedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    Instant expiresAt = blockedAt.plus(Duration.ofHours(1));
    doReturn(blockedAt).when(clock).instant();
    blockIp(admin, csrf, IPV6, "차단 만료 경계 확인", 60L);

    // PostgreSQL에 전달하기 전 정밀도를 맞춰 만료 1ns 전에도 차단이 유지되는지 확인한다.
    doReturn(expiresAt.minusNanos(1)).when(clock).instant();
    assertIpBlocked(get(TIMER_PATH).secure(true).with(remoteAddress(IPV6)).cookie(guest.cookie()), expiresAt);

    doReturn(expiresAt).when(clock).instant();
    mvc.perform(get(TIMER_PATH).secure(true).with(remoteAddress(IPV6)).cookie(guest.cookie()))
        .andExpect(status().isOk());
    revisit(guest, IPV6);
  }

  @Test
  @DisplayName("관리자가 만료 전에 차단을 수동 해제하면 즉시 가입이 가능하다")
  void allowsRequestsImmediatelyAfterManualRelease() throws Exception {
    var admin = loginAsAdministrator();
    var csrf = getOperatorCsrf(admin);
    Instant blockedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    Instant expiresAt = blockedAt.plus(Duration.ofHours(1));
    Instant releasedAt = blockedAt.plus(Duration.ofMinutes(5));
    doReturn(blockedAt).when(clock).instant();
    long blockId = blockIp(admin, csrf, IPV4, "수동 해제 확인", 60L);

    String nickname = "해제 뒤 가입";
    doReturn(releasedAt).when(clock).instant();
    assertIpBlocked(signupRequest(nickname, IPV4), expiresAt);
    mvc.perform(releaseIpRequest(admin, csrf, blockId, "검토 후 해제"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.releasedAt").value(releasedAt.toString()));

    signUp(nickname, IPV4);
  }

  @Test
  @DisplayName("IP 차단이 커밋되면 같은 게스트의 차단 IP 탭만 종료되고 새 핸드셰이크는 403이다")
  void closesOnlyStompTabsAtBlockedIpAfterCommit() throws Exception {
    var guest = signUp("STOMP 탭 구분", IPV6);

    try (var blockedTab = openStompTab(guest, IPV4); var otherTab = openStompTab(guest, IPV6)) {
      new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
        saveIpBlock(IPV4);
        // DB 트랜잭션을 커밋하기 전에는 차단 대상 탭도 구독과 전송이 가능하다.
        assertStompResponds(blockedTab);
      });

      assertStompClosedByIpBlock(blockedTab);
      assertStompHandshakeForbidden(guest, IPV4);
      assertStompResponds(otherTab);
      assertThat(otherTab.closed).isNotDone();
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"missing", "expired", "revoked"})
  @DisplayName("게스트 행이 유효해도 세션이 없거나 만료·폐기되면 STOMP 핸드셰이크는 401이다")
  void rejectsStompHandshakeWithInvalidLoginSession(String state) throws Exception {
    var guest = signUp("연결 " + state, IPV4);
    String hash = tokenHash(guest);
    String invalidation = switch (state) {
      case "missing" -> "DELETE FROM guest_session WHERE token_hash = ?";
      case "expired" -> """
          UPDATE guest_session SET created_at = CURRENT_TIMESTAMP - INTERVAL '2 days',
              expires_at = CURRENT_TIMESTAMP - INTERVAL '1 day' WHERE token_hash = ?
          """;
      case "revoked" -> "UPDATE guest_session SET revoked_at = CURRENT_TIMESTAMP WHERE token_hash = ?";
      default -> throw new IllegalArgumentException(state);
    };
    new TransactionTemplate(transactionManager).executeWithoutResult(ignored -> {
      jdbc.update("UPDATE guest SET auth_token_hash = ? WHERE guest_id = ?", hash, guest.guestId());
      assertThat(jdbc.update(invalidation, hash)).isEqualTo(1);
    });

    assertThat(expiresAt(guest.guestId())).isAfter(Instant.now());
    assertStompHandshakeStatus(guest, IPV4, 401);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  @DisplayName("STOMP 활동 중 만료·폐기가 확인된 세션의 탭만 종료하고 다른 기기는 유지한다")
  void closesOnlyTabsUsingTheInvalidLoginSession(boolean revoked) throws Exception {
    var guest = signUp(revoked ? "기기별 폐기" : "기기별 만료", IPV4);
    String primaryHash = tokenHash(guest);
    String otherToken = guestTokens.generate();
    String otherHash = guestTokens.hashForLookup(otherToken);
    Instant expiresAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).plusSeconds(300);
    new TransactionTemplate(transactionManager).executeWithoutResult(ignored -> {
      jdbc.update("UPDATE guest_session SET expires_at = ? WHERE token_hash = ?",
          expiresAt.atOffset(ZoneOffset.UTC), primaryHash);
      jdbc.update("""
          INSERT INTO guest_session (guest_id, token_hash, expires_at)
          VALUES (?, ?, CURRENT_TIMESTAMP + INTERVAL '1 day')
          """, guest.guestId(), otherHash);
    });
    var otherDevice = new GuestSession(guest.guestId(), guest.nickname(), new Cookie(COOKIE_NAME, otherToken));
    doReturn(expiresAt.minusMillis(1)).when(clock).instant();

    // 같은 세션은 IP가 다른 두 탭에서 쓰고, 다른 기기는 차단 대상 탭과 같은 IP에서 연결한다.
    try (var firstTab = openStompTab(guest, IPV4);
         var secondTab = openStompTab(guest, IPV6);
         var otherTab = openStompTab(otherDevice, IPV4)) {
      assertStompResponds(firstTab);
      assertStompResponds(secondTab);
      assertStompResponds(otherTab);

      if (revoked) {
        new TransactionTemplate(transactionManager).executeWithoutResult(ignored ->
            assertThat(jdbc.update("UPDATE guest_session SET revoked_at = CURRENT_TIMESTAMP WHERE token_hash = ?",
                primaryHash)).isEqualTo(1));
        // DB에서 폐기한 세션의 새 연결은 즉시 거부된다. 기존 연결은 캐시 마감에 확인한다.
        assertStompHandshakeStatus(guest, IPV4, 401);
      }

      doReturn(expiresAt).when(clock).instant();
      String probe = "SEND\ndestination:/app/timer/test\ncontent-length:0\n\n\0";
      firstTab.send(probe);
      assertStompClosed(firstTab, "SESSION_INVALID");
      secondTab.send(probe);
      assertStompClosed(secondTab, "SESSION_INVALID");
      assertStompResponds(otherTab);
      assertThat(otherTab.closed).isNotDone();
    }
  }

  @Test
  @DisplayName("IP 차단을 롤백하면 기존 STOMP 연결이 유지되고 새 핸드셰이크도 허용된다")
  void keepsStompConnectedWhenIpBlockRollsBack() throws Exception {
    var guest = signUp("STOMP 롤백", IPV4);

    try (var existingTab = openStompTab(guest, IPV4)) {
      new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
        saveIpBlock(IPV4);
        transaction.setRollbackOnly();
      });

      assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ip_block", Long.class)).isZero();
      assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ip_block_audit", Long.class)).isZero();
      assertStompResponds(existingTab);
      assertThat(existingTab.closed).isNotDone();
      try (var newTab = openStompTab(guest, IPV4)) {
        assertStompResponds(newTab);
      }
    }
  }

  @Test
  @DisplayName("STOMP는 차단 만료 직전까지 403이고 정확히 만료 시각부터 재접속할 수 있다")
  void acceptsStompReconnectExactlyAtIpBlockExpiration() throws Exception {
    var guest = signUp("STOMP 만료", IPV6);
    var admin = loginAsAdministrator();
    var csrf = getOperatorCsrf(admin);
    Instant blockedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    Instant expiresAt = blockedAt.plus(Duration.ofHours(1));
    doReturn(blockedAt).when(clock).instant();
    try (var previousTab = openStompTab(guest, IPV6)) {
      blockIp(admin, csrf, IPV6, "STOMP 만료 경계 확인", 60L);
      assertStompClosedByIpBlock(previousTab);
    }

    doReturn(expiresAt.minusNanos(1)).when(clock).instant();
    assertStompHandshakeForbidden(guest, IPV6);

    doReturn(expiresAt).when(clock).instant();
    try (var tab = openStompTab(guest, IPV6)) {
      assertStompResponds(tab);
    }
  }

  @Test
  @DisplayName("관리자가 수동 해제하면 같은 IP에서 즉시 STOMP에 재접속할 수 있다")
  void acceptsStompReconnectImmediatelyAfterManualRelease() throws Exception {
    var guest = signUp("STOMP 해제", IPV4);
    var admin = loginAsAdministrator();
    var csrf = getOperatorCsrf(admin);
    Instant blockedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    Instant releasedAt = blockedAt.plus(Duration.ofMinutes(5));
    doReturn(blockedAt).when(clock).instant();
    long blockId;
    try (var previousTab = openStompTab(guest, IPV4)) {
      blockId = blockIp(admin, csrf, IPV4, "STOMP 수동 해제 확인", 60L);
      assertStompClosedByIpBlock(previousTab);
    }

    doReturn(releasedAt).when(clock).instant();
    assertStompHandshakeForbidden(guest, IPV4);
    mvc.perform(releaseIpRequest(admin, csrf, blockId, "STOMP 접속 허용"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.releasedAt").value(releasedAt.toString()));

    try (var tab = openStompTab(guest, IPV4)) {
      assertStompResponds(tab);
    }
  }

  @Test
  @DisplayName("늦은 IP 차단 종료 처리는 해제 후 재접속한 STOMP 탭을 닫지 않는다")
  void preservesStompReconnectWhenBlockListenerRunsAfterRelease() throws Exception {
    var guest = signUp("STOMP 해제 경합", IPV4);
    var admin = loginAsAdministrator();
    var csrf = getOperatorCsrf(admin);
    var closeStarted = new CountDownLatch(1);
    var continueClose = new CountDownLatch(1);
    doAnswer(invocation -> {
      closeStarted.countDown();
      assertThat(continueClose.await(15, SECONDS)).as("차단 탭 종료 처리 재개").isTrue();
      return invocation.callRealMethod();
    }).when(stompSessions).onIpAddressBlocked(any(IpAddressBlocked.class));

    try (var previousTab = openStompTab(guest, IPV4)) {
      var blockRequest = CompletableFuture.runAsync(() -> saveIpBlock(IPV4));
      try {
        // DB 커밋은 끝났지만 기존 탭을 찾기 전인 시점에 수동 해제와 새 연결을 먼저 완료한다.
        assertThat(closeStarted.await(5, SECONDS)).as("차단 커밋 후 리스너 진입").isTrue();
        long blockId = jdbc.queryForObject("SELECT id FROM ip_block", Long.class);
        assertStompHandshakeForbidden(guest, IPV4);
        mvc.perform(releaseIpRequest(admin, csrf, blockId, "탭 종료 처리 전에 해제"))
            .andExpect(status().isOk());

        try (var reconnectedTab = openStompTab(guest, IPV4)) {
          continueClose.countDown();
          blockRequest.get(5, SECONDS);
          assertStompClosedByIpBlock(previousTab);
          assertStompResponds(reconnectedTab);
          assertThat(reconnectedTab.closed).isNotDone();
        }
      } finally {
        continueClose.countDown();
        blockRequest.get(5, SECONDS);
      }
    }
  }

  private void saveIpBlock(String ipAddress) {
    long operatorId = jdbc.queryForObject("SELECT id FROM operator_account WHERE login_id = ?",
        Long.class, ADMIN_LOGIN_ID);
    adminIpBlocks.block(operatorId, OperatorRole.ADMIN,
        new AdminIpBlockRequest(ipAddress, "STOMP 차단 트랜잭션 확인", BigDecimal.valueOf(60)));
  }

  private StompTab openStompTab(GuestSession guest, String ipAddress) throws Exception {
    var tab = new StompTab();
    tab.socket = openWebSocket(guest, ipAddress, tab).get(5, SECONDS);
    try {
      tab.send("CONNECT\naccept-version:1.2\nhost:localhost\n\n\0");
      assertThat(tab.nextFrame()).startsWith("CONNECTED\n");
      return tab;
    } catch (RuntimeException | AssertionError failure) {
      tab.close();
      throw failure;
    }
  }

  private void assertStompHandshakeForbidden(GuestSession guest, String ipAddress) {
    assertStompHandshakeStatus(guest, ipAddress, 403);
  }

  private void assertStompHandshakeStatus(GuestSession guest, String ipAddress, int status) {
    var handshake = openWebSocket(guest, ipAddress, new WebSocket.Listener() {}).thenAccept(WebSocket::abort);
    assertThatThrownBy(() -> handshake.get(5, SECONDS))
        .hasCauseInstanceOf(WebSocketHandshakeException.class)
        .extracting(failure -> ((WebSocketHandshakeException) failure.getCause()).getResponse().statusCode())
        .isEqualTo(status);
  }

  private void assertStompClosedByIpBlock(StompTab tab) {
    assertStompClosed(tab, "IP_BLOCKED");
  }

  private void assertStompClosed(StompTab tab, String reason) {
    assertThat(tab.closed).succeedsWithin(Duration.ofSeconds(5)).satisfies(closeStatus -> {
      assertThat(closeStatus.getCode()).isEqualTo(1008);
      assertThat(closeStatus.getReason()).isEqualTo(reason);
    });
  }

  private CompletableFuture<WebSocket> openWebSocket(GuestSession guest, String ipAddress,
      WebSocket.Listener listener) {
    return STOMP_HTTP.newWebSocketBuilder().subprotocols("v12.stomp")
        .connectTimeout(Duration.ofSeconds(5))
        .header(HttpHeaders.COOKIE, COOKIE_NAME + "=" + guest.cookie().getValue())
        .header("X-Forwarded-For", ipAddress)
        .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws-stomp"), listener);
  }

  private void assertStompResponds(StompTab tab) {
    String id = UUID.randomUUID().toString();
    tab.send("SUBSCRIBE\nid:" + id + "\ndestination:/user/queue/timer\n\n\0");
    tab.send("SEND\ndestination:/app/timer/test\ncontent-length:0\n\n\0");
    assertThat(tab.nextFrame()).startsWith("MESSAGE\n").contains("subscription:" + id + "\n", "\"TIMER_TEST\"");
    tab.send("UNSUBSCRIBE\nid:" + id + "\n\n\0");
  }

  private void assertIpBlocked(MockHttpServletRequestBuilder request, Instant expiresAt) throws Exception {
    mvc.perform(request)
        .andExpect(status().isForbidden())
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(jsonPath("$.code").value(403))
        .andExpect(jsonPath("$.message").value("운영 정책에 따라 이 IP의 서비스 이용이 제한되었습니다."))
        .andExpect(jsonPath("$.data.reasonCode").value("IP_BLOCKED"))
        .andExpect(jsonPath("$.data.expiresAt").value(expiresAt.toString()))
        .andExpect(jsonPath("$.data.reason").doesNotExist());
  }

  private void assertIpBlockAuditCommitRejected(MockHttpServletRequestBuilder request) throws Exception {
    var result = mvc.perform(request)
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.data.blockId").doesNotExist())
        .andReturn();
    assertThat(result.getResolvedException()).rootCause().isInstanceOfSatisfying(SQLException.class, failure -> {
      assertThat(failure.getSQLState()).isEqualTo("23503");
      assertThat(failure.getMessage()).contains("reject_test_ip_block_audit");
    });
  }

  private void assertOnlyUnreleasedIpBlock(long blockId) {
    assertThat(jdbc.queryForList("SELECT id FROM ip_block", Long.class)).containsExactly(blockId);
    assertThat(jdbc.queryForObject("SELECT released_at FROM ip_block WHERE id = ?", OffsetDateTime.class,
        blockId)).isNull();
    assertThat(jdbc.queryForList("SELECT action FROM ip_block_audit", String.class)).containsExactly("BLOCK");
  }

  private MockHttpServletRequestBuilder ipBlockRequest(MockHttpSession session, String path) {
    return post(path).secure(true).session(session).contentType(MediaType.APPLICATION_JSON);
  }

  private String ipBlockReleasePath(long blockId) {
    return ADMIN_IP_BLOCKS_PATH + "/" + blockId + "/release";
  }

  private MockHttpServletRequestBuilder releaseIpRequest(MockHttpSession admin, CsrfHeader csrf,
      long blockId, String reason) {
    return ipBlockRequest(admin, ipBlockReleasePath(blockId)).header(csrf.name(), csrf.token())
        .content(objectMapper.writeValueAsString(Map.of("reason", reason)));
  }

  private long blockIp(MockHttpSession admin, CsrfHeader csrf, String address, String reason, long durationMinutes)
      throws Exception {
    var response = mvc.perform(ipBlockRequest(admin, ADMIN_IP_BLOCKS_PATH).header(csrf.name(), csrf.token())
            .content(objectMapper.writeValueAsString(Map.of(
                "ipAddress", address, "reason", reason, "durationMinutes", durationMinutes))))
        .andExpect(status().isCreated())
        .andReturn().getResponse();
    return objectMapper.readTree(response.getContentAsString()).path("data").path("blockId").asLong();
  }

  private MockHttpSession loginAsAdministrator() throws Exception {
    return loginAsOperator(ADMIN_LOGIN_ID, ADMIN_PASSWORD);
  }

  private MockHttpSession loginAsManager(long guestId, String loginId) throws Exception {
    var manager = OperatorAccount.createManager(guestId);
    manager.registerManagerCredentials(loginId, passwordEncoder.encode(ADMIN_PASSWORD));
    operatorAccounts.saveAndFlush(manager);
    return loginAsOperator(loginId, ADMIN_PASSWORD);
  }

  private MockHttpSession loginAsOperator(String loginId, String password) throws Exception {
    var session = new MockHttpSession();
    var csrf = getOperatorCsrf(session);
    var login = mvc.perform(post(ADMIN_AUTH_PATH + "/login").secure(true).session(session)
            .header(csrf.name(), csrf.token())
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of(
                "loginId", loginId, "password", password))))
        .andExpect(status().isNoContent()).andReturn();
    return (MockHttpSession) login.getRequest().getSession(false);
  }

  private CsrfHeader getOperatorCsrf(MockHttpSession session) throws Exception {
    var response = mvc.perform(get(ADMIN_AUTH_PATH + "/csrf").secure(true).session(session))
        .andExpect(status().isOk()).andReturn().getResponse();
    var csrf = objectMapper.readTree(response.getContentAsString()).path("data");
    return new CsrfHeader(csrf.path("headerName").asString(), csrf.path("token").asString());
  }

  private MockHttpServletRequestBuilder revealIpRequest(MockHttpSession session, long guestId) {
    return post(IP_REVEAL_PATH, guestId).secure(true).session(session)
        .contentType(MediaType.APPLICATION_JSON).content(REVEAL_BODY);
  }

  private void assertRevealedIp(MockHttpSession admin, CsrfHeader csrf, long guestId,
      String address, Instant collectedAt) throws Exception {
    var response = mvc.perform(revealIpRequest(admin, guestId).header(csrf.name(), csrf.token()))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(jsonPath("$.data.guestId").value(guestId))
        .andExpect(jsonPath("$.data.ipAddress").value(address))
        .andReturn().getResponse();
    var data = objectMapper.readTree(response.getContentAsString()).path("data");
    assertThat(Instant.parse(data.path("collectedAt").asString())).isEqualTo(collectedAt);
  }

  private void assertRevealAudit(long operatorId, long guestId, Instant viewedAt) {
    // 전체 열을 조회해 감사 테이블과 레코드에 어떤 값이 저장됐는지 함께 확인한다.
    var audit = jdbc.queryForMap("SELECT * FROM guest_ip_reveal_audit WHERE guest_id = ?", guestId);
    assertThat(audit).containsOnlyKeys("id", "actor_operator_id", "actor_role", "guest_id", "reason", "viewed_at")
        .containsEntry("actor_operator_id", operatorId)
        .containsEntry("actor_role", OperatorRole.ADMIN.name())
        .containsEntry("guest_id", guestId)
        .containsEntry("reason", REVEAL_REASON);
    assertThat(audit.get("viewed_at")).isInstanceOfSatisfying(Timestamp.class,
        time -> assertThat(time.toInstant()).isEqualTo(viewedAt));
  }

  private long revealAuditCount(long guestId) {
    return jdbc.queryForObject("SELECT count(*) FROM guest_ip_reveal_audit WHERE guest_id = ?",
        Long.class, guestId);
  }

  private String readGuestDetail(MockHttpSession admin, long guestId) throws Exception {
    return mvc.perform(get(ADMIN_GUESTS_PATH + "/{guestId}", guestId).secure(true).session(admin))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
  }

  private void assertMaskedIp(MockHttpSession admin, GuestSession guest, String rawIp,
      String maskedIp, Instant collectedAt) throws Exception {
    String response = readGuestDetail(admin, guest.guestId());
    assertThat(response).doesNotContain(rawIp);
    var ip = objectMapper.readTree(response).path("data").path("lastAccessIp");
    assertThat(ip.size()).isEqualTo(2);
    assertThat(ip.path("maskedIp").asString()).isEqualTo(maskedIp);
    assertThat(Instant.parse(ip.path("collectedAt").asString())).isEqualTo(collectedAt);
  }

  private void assertNullIp(MockHttpSession admin, GuestSession guest) throws Exception {
    String response = readGuestDetail(admin, guest.guestId());
    assertThat(objectMapper.readTree(response).path("data").path("lastAccessIp").isNull())
        .as("%s 게스트의 lastAccessIp", guest.nickname()).isTrue();
  }

  private void setIpCollectedAt(long guestId, Instant collectedAt) {
    assertThat(jdbc.update("UPDATE guest_last_access_ip SET collected_at = ? WHERE guest_id = ?",
        collectedAt.atOffset(ZoneOffset.UTC), guestId)).isEqualTo(1);
  }

  private PausedWriter pauseIpWriter() throws Exception {
    var started = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    Future<?> worker = ipExecutor.submit(() -> {
      started.countDown();
      assertThat(release.await(30, SECONDS)).as("IP 저장 작업 스레드 재개").isTrue();
      return null;
    });
    try {
      assertThat(started.await(5, SECONDS)).as("IP 저장 작업 스레드 대기").isTrue();
      return new PausedWriter(release, worker);
    } catch (InterruptedException | AssertionError failure) {
      release.countDown();
      throw failure;
    }
  }

  private GuestSession signUp(String nickname, String address, String... forwardedFor) throws Exception {
    Instant startedAt = Instant.now();
    var response = mvc.perform(signupRequest(nickname, address, forwardedFor))
        .andExpect(status().isNoContent())
        .andExpect(content().string(""))
        .andReturn().getResponse();
    long guestId = guestIdOf(nickname);
    Cookie cookie = response.getCookie(COOKIE_NAME);
    assertThat((long) cookie.getMaxAge()).isBetween(
        Duration.between(Instant.now(), expiresAt(guestId)).getSeconds(),
        Duration.between(startedAt, expiresAt(guestId)).getSeconds());
    return new GuestSession(guestId, nickname, cookie);
  }

  private String legacyTokenHash(long guestId) {
    return jdbc.queryForObject("SELECT auth_token_hash FROM guest WHERE guest_id = ?", String.class, guestId);
  }

  private String tokenHash(GuestSession guest) {
    return guestTokens.hashForLookup(guest.cookie().getValue());
  }

  private Map<String, Object> storedSession(String tokenHash) {
    return jdbc.queryForMap("SELECT id, guest_id, created_at, expires_at FROM guest_session WHERE token_hash = ?",
        tokenHash);
  }

  private MockHttpServletRequestBuilder signupRequest(String nickname, String address, String... forwardedFor) {
    return post(SIGNUP_PATH).secure(true).with(remoteAddress(address, forwardedFor))
        .contentType(MediaType.APPLICATION_JSON)
        .content("""
            {"nickname":"%s"}
            """.formatted(nickname));
  }

  private void revisit(GuestSession guest, String address, String... forwardedFor) throws Exception {
    Instant startedAt = Instant.now();
    var response = mvc.perform(revisitRequest(guest, address, forwardedFor))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.guestProfile.nickname").value(guest.nickname()))
        .andExpect(cookie().value(COOKIE_NAME, guest.cookie().getValue()))
        .andReturn().getResponse();
    Instant completedAt = Instant.now();
    Instant expiration = expiresAt(guest.guestId());
    assertThat((long) response.getCookie(COOKIE_NAME).getMaxAge()).isBetween(
        Duration.between(completedAt, expiration).getSeconds(),
        Duration.between(startedAt, expiration).getSeconds());
  }

  private MockHttpServletRequestBuilder revisitRequest(GuestSession guest, String address, String... forwardedFor) {
    return post(ME_PATH).secure(true).cookie(guest.cookie()).with(remoteAddress(address, forwardedFor));
  }

  private RequestPostProcessor remoteAddress(String address, String... forwardedFor) {
    return request -> {
      request.setRemoteAddr(address);
      for (String headerValue : forwardedFor) {
        request.addHeader("X-Forwarded-For", headerValue);
      }
      return request;
    };
  }

  private void withRequestAddress(String address, Runnable operation) {
    var previous = RequestContextHolder.getRequestAttributes();
    var request = new MockHttpServletRequest();
    request.setRemoteAddr(address);
    var attributes = new ServletRequestAttributes(request);
    RequestContextHolder.setRequestAttributes(attributes);
    try {
      operation.run();
    } finally {
      RequestContextHolder.setRequestAttributes(previous);
      attributes.requestCompleted();
    }
  }

  private long guestIdOf(String nickname) {
    return jdbc.queryForObject("SELECT guest_id FROM guest WHERE nickname = ?", Long.class, nickname);
  }

  private Instant lastSeenAt(long guestId) {
    return jdbc.queryForObject("SELECT last_seen_at FROM guest WHERE guest_id = ?",
        OffsetDateTime.class, guestId).toInstant();
  }

  private Instant expiresAt(long guestId) {
    return jdbc.queryForObject("SELECT expires_at FROM guest WHERE guest_id = ?",
        OffsetDateTime.class, guestId).toInstant();
  }

  private List<StoredIp> storedIps(long guestId) {
    return jdbc.query("""
        SELECT host(ip_address), collected_at FROM guest_last_access_ip WHERE guest_id = ?
        """, (row, index) -> new StoredIp(row.getString(1),
        row.getObject(2, OffsetDateTime.class).toInstant()), guestId);
  }

  private double dropped(String reason) {
    return meters.get("guest.access.ip.dropped").tag("reason", reason).counter().count();
  }

  private static String jdbcUrl() {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  private record GuestSession(long guestId, String nickname, Cookie cookie) {
  }

  private record StoredIp(String address, Instant collectedAt) {
  }

  private record CsrfHeader(String name, String token) {
  }

  private static final class StompTab implements WebSocket.Listener, AutoCloseable {

    private final StringBuilder incoming = new StringBuilder();
    private final BlockingQueue<String> frames = new LinkedBlockingQueue<>();
    private final CompletableFuture<CloseStatus> closed = new CompletableFuture<>();
    private WebSocket socket;

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
      incoming.append(data);
      if (last) {
        String frame = incoming.toString();
        incoming.setLength(0);
        if (!frame.isBlank()) {
          frames.add(frame);
        }
      }
      webSocket.request(1);
      return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
      closed.complete(new CloseStatus(statusCode, reason));
      return null;
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
      closed.completeExceptionally(error);
    }

    private void send(String frame) {
      socket.sendText(frame, true).orTimeout(5, SECONDS).join();
    }

    private String nextFrame() {
      return await().atMost(Duration.ofSeconds(5)).until(frames::poll, Objects::nonNull);
    }

    @Override
    public void close() {
      socket.abort();
    }
  }

  private record PausedWriter(CountDownLatch release, Future<?> worker) implements AutoCloseable {

    @Override
    public void close() throws Exception {
      release.countDown();
      worker.get(5, SECONDS);
    }
  }
}
