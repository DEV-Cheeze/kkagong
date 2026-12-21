package kkagong.be.domain.admin.controller;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import kkagong.be.domain.admin.entity.GuestNicknameAudit;
import kkagong.be.domain.admin.entity.GuestNicknameAudit.Action;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.GuestNicknameAuditRepository;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.guest.repository.GuestSessionRepository;
import kkagong.be.domain.guest.service.SessionTokenGenerator;
import kkagong.be.domain.room.service.RoomService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "server.address=127.0.0.1",
    "spring.jpa.show-sql=false",
    "kkagong.admin.bootstrap.login-id=",
    "kkagong.admin.bootstrap.password=",
    "kkagong.guest.expiration-cleanup-cron=-"
})
@AutoConfigureTestDatabase(replace = Replace.NONE)
@ActiveProfiles("postgresql")
@TestInstance(Lifecycle.PER_CLASS)
class GuestNicknamePostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER =
      System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD =
      System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final String SCHEMA = "guest_nickname_" + UUID.randomUUID().toString().replace("-", "");
  private static final String AUTH_PATH = "/api/v1/admin/auth";
  private static final String GUESTS_PATH = "/api/v1/admin/guests";
  private static final String LOGIN_ID = "nickname-postgres-admin";
  private static final String PASSWORD = "nickname-integration-test-password";

  private final HttpClient http = HttpClient.newHttpClient();
  private final WebSocketStompClient stomp = new WebSocketStompClient(new StandardWebSocketClient());
  private long operatorId;

  @LocalServerPort
  private int port;

  @Autowired
  private GuestRepository guests;

  @Autowired
  private GuestSessionRepository guestSessions;

  @Autowired
  private GuestNicknameAuditRepository nicknameAudits;

  @Autowired
  private OperatorAccountRepository operators;

  @Autowired
  private PasswordEncoder passwordEncoder;

  @Autowired
  private SessionTokenGenerator guestTokens;

  @Autowired
  private RoomService roomService;

  @Autowired
  @Qualifier("brokerChannel")
  private AbstractMessageChannel brokerChannel;

  @Autowired
  private ObjectMapper objectMapper;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> jdbcUrl(SCHEMA));
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
  }

  @BeforeAll
  void createAdmin() {
    operatorId = operators.saveAndFlush(
        OperatorAccount.createInitialAdmin(LOGIN_ID, passwordEncoder.encode(PASSWORD))).getOperatorId();
  }

  @AfterAll
  void closeClientsAndDropTestSchema() {
    stomp.stop();
    http.close();
    dropSchema(SCHEMA);
  }

  @Test
  @DisplayName("V15의 게스트와 설정을 유지하며 V16 감사 테이블을 적용한다")
  void upgradesFromV15AndPreservesGuestData() {
    String upgradeSchema = SCHEMA + "_v15";
    var dataSource = postgresDataSource(jdbcUrl(upgradeSchema));
    var database = new JdbcTemplate(dataSource);
    var migration = Flyway.configure().dataSource(dataSource).schemas(upgradeSchema);
    OffsetDateTime lastSeenAt = OffsetDateTime.now(ZoneOffset.UTC).withNano(0);

    try {
      migration.target("15").load().migrate();
      long guestId = database.queryForObject("""
          INSERT INTO guest (auth_token_hash, nickname, character_type, drink_type, last_seen_at, expires_at)
          VALUES (?, '기존 게스트', 'Default_Female', 'CafeLatte_ICE', ?, ?) RETURNING guest_id
          """, Long.class, UUID.randomUUID().toString(), lastSeenAt, lastSeenAt.plusDays(30));
      database.update("""
          INSERT INTO guest_setting (guest_id, focus_minutes, master_muted) VALUES (?, 45, TRUE)
          """, guestId);
      var beforeGuest = database.queryForMap("SELECT * FROM guest WHERE guest_id = ?", guestId);
      var beforeSettings = database.queryForMap("SELECT * FROM guest_setting WHERE guest_id = ?", guestId);

      migration.target("16").load().migrate();

      assertThat(database.queryForObject("""
          SELECT success FROM flyway_schema_history WHERE version = '16'
          """, Boolean.class)).isTrue();
      assertThat(database.queryForMap("SELECT * FROM guest WHERE guest_id = ?", guestId))
          .isEqualTo(beforeGuest);
      assertThat(database.queryForMap("SELECT * FROM guest_setting WHERE guest_id = ?", guestId))
          .isEqualTo(beforeSettings);
      assertThat(database.queryForObject("SELECT count(*) FROM guest_nickname_audit", Long.class))
          .isZero();
    } finally {
      dropSchema(upgradeSchema);
    }
  }

  @Test
  @DisplayName("PostgreSQL에 변경·초기화와 감사가 함께 커밋된 뒤 STOMP 통지를 보낸다")
  void changesAndResetsNicknameWithCommittedAuditAndRoomUpdates() throws Exception {
    var admin = login();
    var guest = createGuest("기존 닉네임");
    long guestId = guest.guestId();
    var room = roomService.joinRoom(guestId);
    UUID participationId = room.participants().get(guestId).participationId();
    String topic = "/topic/rooms/" + room.roomId();
    var publications = new CopyOnWriteArrayList<CommittedNickname>();
    var commitProbe = observeCommittedNickname(topic, guestId, publications);
    brokerChannel.addInterceptor(commitProbe);
    try {
      StompSession tab = openGuestTab(guest);
      try {
        var roomUpdates = subscribe(tab, topic);
        var subscriptionProbe = subscribe(tab, "/user/queue/timer");
        tab.send("/app/timer/test", new byte[0]);
        JsonNode probe = subscriptionProbe.poll(5, SECONDS);
        assertThat(probe).as("STOMP 구독 확인").isNotNull();
        assertThat(probe.path("type").asString()).isEqualTo("TIMER_TEST");

        assertNicknameResponse(
            changeNickname(admin, guestId, "  수정 닉네임  ", "  신고 확인  "), guestId, "수정 닉네임");
        assertRoomNickname(roomUpdates.poll(5, SECONDS), participationId, "수정 닉네임");
        assertNicknameResponse(resetNickname(admin, guestId, "초기화 요청"), guestId, "까공이");
        assertRoomNickname(roomUpdates.poll(5, SECONDS), participationId, "까공이");

        assertThat(guests.findById(guestId)).map(Guest::getNickname).contains("까공이");
        assertThat(auditsFor(guestId))
            .extracting(GuestNicknameAudit::getActorOperatorId, GuestNicknameAudit::getActorRole,
                GuestNicknameAudit::getAction, GuestNicknameAudit::getReason,
                GuestNicknameAudit::getPreviousNickname, GuestNicknameAudit::getNewNickname)
            .containsExactly(
                tuple(operatorId, OperatorRole.ADMIN, Action.CHANGE, "신고 확인", "기존 닉네임", "수정 닉네임"),
                tuple(operatorId, OperatorRole.ADMIN, Action.RESET, "초기화 요청", "수정 닉네임", "까공이"));
        assertThat(publications).containsExactly(
            new CommittedNickname("수정 닉네임", 1), new CommittedNickname("까공이", 2));
      } finally {
        if (tab.isConnected()) {
          tab.disconnect();
        }
      }
    } finally {
      brokerChannel.removeInterceptor(commitProbe);
      roomService.leaveRoom(guestId);
    }
  }

  @Test
  @DisplayName("PostgreSQL에서 감사 제약이 커밋 시 실패하면 닉네임을 롤백하고 방 통지 0건을 유지한다")
  void rollsBackNicknameAndSuppressesRoomUpdatesWhenDeferredAuditConstraintFails() throws Exception {
    var admin = login();
    String originalNickname = "롤백 테스트";
    long guestId = createGuest(originalNickname).guestId();
    var room = roomService.joinRoom(guestId);
    var database = new JdbcTemplate(postgresDataSource(jdbcUrl(SCHEMA)));
    var publications = new CopyOnWriteArrayList<CommittedNickname>();
    var commitProbe = observeCommittedNickname("/topic/rooms/" + room.roomId(), guestId, publications);
    brokerChannel.addInterceptor(commitProbe);
    try {
      // 감사 INSERT와 이벤트 등록을 거친 트랜잭션을 커밋 시점의 FK 검사에서 실패시킨다.
      database.execute("CREATE TABLE nickname_audit_test_guest (guest_id BIGINT PRIMARY KEY)");
      database.execute("""
          ALTER TABLE guest_nickname_audit ADD CONSTRAINT reject_nickname_test_audit
          FOREIGN KEY (guest_id) REFERENCES nickname_audit_test_guest (guest_id)
          DEFERRABLE INITIALLY DEFERRED NOT VALID
          """);

      assertRolledBack(changeNickname(admin, guestId, "수정 닉네임", "변경 요청"), guestId, originalNickname);
      assertRolledBack(resetNickname(admin, guestId, "초기화 요청"), guestId, originalNickname);
      assertThat(publications).as("커밋에 실패한 트랜잭션의 방 통지").isEmpty();
    } finally {
      brokerChannel.removeInterceptor(commitProbe);
      roomService.leaveRoom(guestId);
      database.execute("ALTER TABLE guest_nickname_audit DROP CONSTRAINT IF EXISTS reject_nickname_test_audit");
      database.execute("DROP TABLE IF EXISTS nickname_audit_test_guest");
    }
  }

  private ChannelInterceptor observeCommittedNickname(String topic, long guestId,
      List<CommittedNickname> publications) {
    // 애플리케이션 트랜잭션에 연결되지 않은 PostgreSQL 커넥션을 사용한다.
    var committedRead = new JdbcTemplate(postgresDataSource(jdbcUrl(SCHEMA)));
    return new ChannelInterceptor() {
      @Override
      public Message<?> preSend(Message<?> message, MessageChannel channel) {
        if (topic.equals(SimpMessageHeaderAccessor.getDestination(message.getHeaders()))) {
          publications.add(committedRead.queryForObject("""
              SELECT g.nickname, count(a.id) FROM guest g
              LEFT JOIN guest_nickname_audit a ON a.guest_id = g.guest_id
              WHERE g.guest_id = ?
              GROUP BY g.guest_id
              """, (row, index) -> new CommittedNickname(row.getString(1), row.getLong(2)), guestId));
        }
        return message;
      }
    };
  }

  private GuestSession createGuest(String nickname) {
    String token = guestTokens.generate();
    Guest guest = Guest.create(null, nickname, null);
    String tokenHash = guestTokens.hashForLookup(token);
    guest.assignToken(tokenHash);
    Guest saved = guests.saveAndFlush(guest);
    Instant now = Instant.now();
    guestSessions.saveAndFlush(new kkagong.be.domain.guest.entity.GuestSession(
        saved, tokenHash, now, now.plus(Duration.ofDays(30))));
    return new GuestSession(saved.getGuestId(), "guestId=" + token);
  }

  private List<GuestNicknameAudit> auditsFor(long guestId) {
    return nicknameAudits.findAll(Sort.by("id")).stream()
        .filter(audit -> audit.getGuestId().equals(guestId))
        .toList();
  }

  private CsrfSession login() throws Exception {
    var initialCsrf = send(request(AUTH_PATH + "/csrf"));
    String payload = objectMapper.writeValueAsString(Map.of("loginId", LOGIN_ID, "password", PASSWORD));
    var login = send(request(AUTH_PATH + "/login")
        .header("Cookie", adminCookie(initialCsrf))
        .header("X-CSRF-TOKEN", csrfToken(initialCsrf))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(payload)));
    assertThat(login.statusCode()).isEqualTo(204);
    String cookie = adminCookie(login);
    return new CsrfSession(cookie, csrfToken(send(request(AUTH_PATH + "/csrf").header("Cookie", cookie))));
  }

  private String adminCookie(HttpResponse<String> response) {
    return response.headers().allValues("Set-Cookie").stream()
        .filter(cookie -> cookie.startsWith("ADMIN_SESSION="))
        .map(cookie -> cookie.split(";", 2)[0])
        .findFirst().orElseThrow();
  }

  private String csrfToken(HttpResponse<String> response) {
    assertThat(response.statusCode()).isEqualTo(200);
    return responseData(response).path("token").asString();
  }

  private HttpResponse<String> changeNickname(CsrfSession admin, long guestId, String nickname,
      String reason) throws Exception {
    return sendNicknameRequest(admin, "PATCH", GUESTS_PATH + "/" + guestId + "/nickname",
        Map.of("nickname", nickname, "reason", reason));
  }

  private HttpResponse<String> resetNickname(CsrfSession admin, long guestId, String reason)
      throws Exception {
    return sendNicknameRequest(admin, "POST", GUESTS_PATH + "/" + guestId + "/nickname/reset",
        Map.of("reason", reason));
  }

  private HttpResponse<String> sendNicknameRequest(CsrfSession admin, String method, String path,
      Map<String, String> payload) throws Exception {
    return send(request(path)
        .header("Cookie", admin.cookie())
        .header("X-CSRF-TOKEN", admin.token())
        .header("Content-Type", "application/json")
        .method(method, HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload))));
  }

  private HttpRequest.Builder request(String path) {
    return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
        .timeout(Duration.ofSeconds(10));
  }

  private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private JsonNode responseData(HttpResponse<String> response) {
    return objectMapper.readTree(response.body()).path("data");
  }

  private StompSession openGuestTab(GuestSession guest) throws Exception {
    var headers = new WebSocketHttpHeaders();
    headers.add("Cookie", guest.cookie());
    return stomp.connectAsync("ws://127.0.0.1:" + port + "/ws-stomp", headers, new StompHeaders(),
        new StompSessionHandlerAdapter() {}).get(5, SECONDS);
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

  private void assertNicknameResponse(HttpResponse<String> response, long guestId, String nickname) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    JsonNode data = responseData(response);
    assertThat(data.path("guestId").asLong()).isEqualTo(guestId);
    assertThat(data.path("nickname").asString()).isEqualTo(nickname);
  }

  private void assertRoomNickname(JsonNode update, UUID participationId, String nickname) {
    assertThat(update).as("PostgreSQL 커밋 후 방 통지").isNotNull();
    assertThat(update.path("type").asString()).isEqualTo("ROOM_MEMBER_UPDATED");
    var data = update.path("data");
    assertThat(data.path("participationId").asString()).isEqualTo(participationId.toString());
    assertThat(data.path("profile").path("nickname").asString()).isEqualTo(nickname);
  }

  private void assertRolledBack(HttpResponse<String> response, long guestId, String previousNickname) {
    assertThat(response.statusCode()).isEqualTo(500);
    assertThat(guests.findById(guestId)).map(Guest::getNickname).contains(previousNickname);
    assertThat(auditsFor(guestId)).isEmpty();
  }

  private static DriverManagerDataSource postgresDataSource(String url) {
    return new DriverManagerDataSource(url, POSTGRES_USER, POSTGRES_PASSWORD);
  }

  private static String jdbcUrl(String schema) {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + schema;
  }

  private static void dropSchema(String schema) {
    new JdbcTemplate(postgresDataSource(POSTGRES_URL)).execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
  }

  private record CsrfSession(String cookie, String token) {
  }

  private record GuestSession(long guestId, String cookie) {
  }

  private record CommittedNickname(String nickname, long auditCount) {
  }
}
