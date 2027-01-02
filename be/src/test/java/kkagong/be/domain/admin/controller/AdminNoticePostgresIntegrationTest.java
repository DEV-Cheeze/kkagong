package kkagong.be.domain.admin.controller;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.lang.reflect.Type;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.admin.service.AdminNoticeService;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.service.AuthService;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.domain.notice.enums.NoticeStatus;
import kkagong.be.domain.notice.event.NoticePublished;
import kkagong.be.domain.notification.service.GuestNotificationCleanupScheduler;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "spring.jpa.show-sql=false",
    "kkagong.guest.expiration-cleanup-cron=-",
    "kkagong.guest.access-ip-cleanup-cron=-",
    "kkagong.admin.moderation-audit-cleanup-cron=-"
})
@AutoConfigureMockMvc
@ActiveProfiles("postgresql")
@Import(AdminNoticePostgresIntegrationTest.NoticeClockConfiguration.class)
class AdminNoticePostgresIntegrationTest {

  private static final String PATH = "/api/v1/admin/notices";
  private static final String PUBLIC_PATH = "/api/v1/notices";
  private static final String AUTH_PATH = "/api/v1/admin/auth";
  private static final String SCHEMA = "admin_notice_test_" + UUID.randomUUID().toString().replace("-", "");
  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final String ADMIN_LOGIN_ID = "notice-initial-admin";
  private static final String MANAGER_LOGIN_ID = "notice-manager";
  private static final String OPERATOR_PASSWORD = "notice-test-password";
  private static final Instant FIRST_PUBLISHED_AT = Instant.now().truncatedTo(ChronoUnit.MICROS);
  private static final String CREATE_BODY = """
      {"title":"  이용 공지  ", "body":"  공지 본문  "}
      """;

  @LocalServerPort
  private int port;

  @Autowired
  private SimpleBrokerMessageHandler stompBroker;

  @Autowired
  private MockMvc mvc;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private PlatformTransactionManager transactions;

  @Autowired
  private GuestService guestService;

  @Autowired
  private AuthService authService;

  @Autowired
  private AdminNoticeService noticeService;

  @Autowired
  private GuestNotificationCleanupScheduler notificationCleanup;

  @Autowired
  private OperatorAccountRepository operatorAccounts;

  @Autowired
  private PasswordEncoder passwordEncoder;

  @Autowired
  private ObjectMapper objectMapper;

  @MockitoSpyBean(name = "noticeTestClock")
  private Clock clock;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", AdminNoticePostgresIntegrationTest::jdbcUrl);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
    registry.add("kkagong.admin.bootstrap.login-id", () -> ADMIN_LOGIN_ID);
    registry.add("kkagong.admin.bootstrap.password", () -> OPERATOR_PASSWORD);
  }

  @BeforeEach
  void clearNotices() {
    new TransactionTemplate(transactions).executeWithoutResult(ignored -> {
      jdbc.update("DELETE FROM notice_broadcast_notification");
      jdbc.update("DELETE FROM notice");
    });
  }

  @AfterAll
  static void dropTestSchema() {
    var cleanup = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  @DisplayName("V31 관리자 공지 GET·HEAD는 관리자만 접근할 수 있다")
  void onlyAdministratorCanReadNoticeListAndDetail() throws Exception {
    assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '31'", Boolean.class))
        .isTrue();
    var admin = login(ADMIN_LOGIN_ID);
    var manager = loginManager();
    long noticeId = createNotice(admin, readCsrf(admin), CREATE_BODY);

    for (String uri : List.of(PATH, PATH + "/" + noticeId)) {
      for (HttpMethod method : List.of(HttpMethod.GET, HttpMethod.HEAD)) {
        mvc.perform(request(method, uri).secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(request(method, uri).secure(true).session(manager)).andExpect(status().isForbidden());
        mvc.perform(request(method, uri).secure(true).session(admin)).andExpect(status().isOk());
      }
    }
  }

  @Test
  @DisplayName("공지 등록·부분 수정·상태 변경·삭제는 관리자와 유효한 운영 CSRF가 필요하다")
  void rejectsUnauthorizedWritesAndMissingOrMismatchedCsrf() throws Exception {
    var admin = login(ADMIN_LOGIN_ID);
    var manager = loginManager();
    var managerCsrf = readCsrf(manager);
    var anonymous = new MockHttpSession();
    var anonymousCsrf = readCsrf(anonymous);
    long noticeId = createNotice(admin, readCsrf(admin), CREATE_BODY);
    String detailPath = PATH + "/" + noticeId;

    // 유효한 CSRF가 있는 매니저와 미인증 요청으로 접근 권한을 별도로 검증한다.
    var writes = List.of(
        new WriteRequest(HttpMethod.POST, PATH, CREATE_BODY),
        new WriteRequest(HttpMethod.PATCH, detailPath, "{\"title\":\"변경 제목\"}"),
        new WriteRequest(HttpMethod.PATCH, detailPath + "/status", "{\"status\":\"PUBLISHED\"}"),
        new WriteRequest(HttpMethod.DELETE, detailPath, ""));
    for (var write : writes) {
      mvc.perform(write.build(admin)).andExpect(status().isForbidden());
      mvc.perform(write.build(admin).header(managerCsrf.name(), managerCsrf.token())).andExpect(status().isForbidden());
      mvc.perform(write.build(manager).header(managerCsrf.name(), managerCsrf.token())).andExpect(status().isForbidden());
      mvc.perform(write.build(anonymous).header(anonymousCsrf.name(), anonymousCsrf.token()))
          .andExpect(status().isUnauthorized());
    }

    assertThat(jdbc.queryForObject("SELECT count(*) FROM notice", Long.class)).isEqualTo(1L);
    mvc.perform(get(detailPath).secure(true).session(admin)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.title").value("이용 공지"))
        .andExpect(jsonPath("$.data.status").value("DRAFT"));
  }

  @Test
  @DisplayName("새 공지는 DRAFT로 저장되고 관리자 목록은 상태별로 최신 등록순 페이지를 반환한다")
  void createsDraftsAndListsNoticesByStatusAndPage() throws Exception {
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    long oldestDraft = createNotice(admin, csrf, CREATE_BODY);
    long published = createNotice(admin, csrf, CREATE_BODY);
    long newestDraft = createNotice(admin, csrf, CREATE_BODY);
    changeStatus(admin, csrf, published, "PUBLISHED").andExpect(status().isOk());

    mvc.perform(get(PATH).secure(true).session(admin).param("size", "2")).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.page").value(0)).andExpect(jsonPath("$.data.size").value(2))
        .andExpect(jsonPath("$.data.totalElements").value(3)).andExpect(jsonPath("$.data.totalPages").value(2))
        .andExpect(jsonPath("$.data.notices.length()").value(2))
        .andExpect(jsonPath("$.data.notices[0].noticeId").value(newestDraft))
        .andExpect(jsonPath("$.data.notices[1].noticeId").value(published));
    mvc.perform(get(PATH).secure(true).session(admin).param("status", "DRAFT").param("size", "1").param("page", "1"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(2))
        .andExpect(jsonPath("$.data.totalPages").value(2)).andExpect(jsonPath("$.data.notices.length()").value(1))
        .andExpect(jsonPath("$.data.notices[0].noticeId").value(oldestDraft));
    mvc.perform(get(PATH).secure(true).session(admin).param("status", "PUBLISHED")).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.notices[0].noticeId").value(published))
        .andExpect(jsonPath("$.data.notices[0].firstPublishedAt").value(FIRST_PUBLISHED_AT.toString()));
  }

  @Test
  @DisplayName("부분 수정은 생략된 내용을 보존하고, 삭제하면 공지와 좋아요가 함께 지워진다")
  void partiallyUpdatesAndDeletesNoticeAndLikes() throws Exception {
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    long noticeId = createNotice(admin, csrf, CREATE_BODY);
    String detailPath = PATH + "/" + noticeId;

    mvc.perform(withCsrf(patch(detailPath), admin, csrf).contentType(MediaType.APPLICATION_JSON)
            .content("{\"title\":\"  새 제목  \"}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.title").value("새 제목"))
        .andExpect(jsonPath("$.data.body").value("공지 본문"));
    mvc.perform(withCsrf(patch(detailPath), admin, csrf).contentType(MediaType.APPLICATION_JSON)
            .content("{\"body\":\"새 본문\"}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.title").value("새 제목"))
        .andExpect(jsonPath("$.data.body").value("새 본문"));
    for (String invalidPatch : List.of("{}", "{\"title\":\" \"}", "{\"title\":\"잘못된 수정\",\"body\":null}")) {
      mvc.perform(withCsrf(patch(detailPath), admin, csrf).contentType(MediaType.APPLICATION_JSON).content(invalidPatch))
          .andExpect(status().isBadRequest());
    }
    mvc.perform(get(detailPath).secure(true).session(admin)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.title").value("새 제목")).andExpect(jsonPath("$.data.body").value("새 본문"));

    changeStatus(admin, csrf, noticeId, "PUBLISHED").andExpect(status().isOk());
    long guestId = signUp("공지 독자");
    new TransactionTemplate(transactions).executeWithoutResult(ignored ->
        jdbc.update("INSERT INTO notice_like (notice_id, guest_id) VALUES (?, ?)", noticeId, guestId));

    mvc.perform(withCsrf(delete(detailPath), admin, csrf)).andExpect(status().isNoContent())
        .andExpect(content().string(""));
    mvc.perform(get(detailPath).secure(true).session(admin)).andExpect(status().isNotFound());
    mvc.perform(get(PATH).secure(true).session(admin)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(0));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM notice_like WHERE notice_id = ?", Long.class, noticeId)).isZero();
  }

  @Test
  @DisplayName("관리자가 게시를 내린 뒤 더 늦게 다시 게시해도 최초 게시 시각이 유지된다")
  void preservesFirstPublicationTimeAcrossUnpublishAndRepublish() throws Exception {
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    long noticeId = createNotice(admin, csrf, CREATE_BODY);

    changeStatus(admin, csrf, noticeId, "PUBLISHED").andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
        .andExpect(jsonPath("$.data.firstPublishedAt").value(FIRST_PUBLISHED_AT.toString()));
    doReturn(FIRST_PUBLISHED_AT.plusSeconds(60)).when(clock).instant();
    changeStatus(admin, csrf, noticeId, "DRAFT").andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("DRAFT"))
        .andExpect(jsonPath("$.data.firstPublishedAt").value(FIRST_PUBLISHED_AT.toString()));
    mvc.perform(get(PATH).secure(true).session(admin).param("status", "PUBLISHED")).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(0));

    doReturn(FIRST_PUBLISHED_AT.plusSeconds(120)).when(clock).instant();
    changeStatus(admin, csrf, noticeId, "PUBLISHED").andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
        .andExpect(jsonPath("$.data.firstPublishedAt").value(FIRST_PUBLISHED_AT.toString()));
    assertThat(jdbc.queryForObject("SELECT first_published_at FROM notice WHERE id = ?", OffsetDateTime.class, noticeId))
        .isEqualTo(FIRST_PUBLISHED_AT.atOffset(ZoneOffset.UTC));
  }

  @Test
  @DisplayName("관리자 공지 변경이 공개 목록·상세에 반영되고 재게시 후에도 최초 게시순이 유지된다")
  void reflectsAdminNoticeLifecycleInPublicReads() throws Exception {
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    // 먼저 등록한 비교 공지를 나중에 게시해 공지 ID와 최초 게시 시각의 정렬 순서를 다르게 만든다.
    long laterPublishedNoticeId = createNotice(admin, csrf, """
        {"title":"다른 공지","body":"비교 공지 본문"}
        """);
    long noticeId = createNotice(admin, csrf, CREATE_BODY);
    String publicDetailPath = PUBLIC_PATH + "/" + noticeId;

    assertPublicNoticeOrder();
    mvc.perform(get(publicDetailPath).secure(true)).andExpect(status().isNotFound());

    changeStatus(admin, csrf, noticeId, "PUBLISHED").andExpect(status().isOk());
    assertPublicNoticeOrder(noticeId)
        .andExpect(jsonPath("$.data.notices[0].title").value("이용 공지"));
    assertPublicNoticeDetail(publicDetailPath, "이용 공지", "공지 본문", FIRST_PUBLISHED_AT);

    Instant laterPublishedAt = FIRST_PUBLISHED_AT.plusSeconds(60);
    doReturn(laterPublishedAt).when(clock).instant();
    changeStatus(admin, csrf, laterPublishedNoticeId, "PUBLISHED").andExpect(status().isOk());
    assertPublicNoticeOrder(laterPublishedNoticeId, noticeId);

    doReturn(FIRST_PUBLISHED_AT.plusSeconds(90)).when(clock).instant();
    mvc.perform(withCsrf(patch(PATH + "/{noticeId}", noticeId), admin, csrf)
            .contentType(MediaType.APPLICATION_JSON).content("""
                {"title":"수정한 공지","body":"수정한 공지 본문"}
                """))
        .andExpect(status().isOk());
    assertPublicNoticeOrder(laterPublishedNoticeId, noticeId)
        .andExpect(jsonPath("$.data.notices[1].title").value("수정한 공지"));
    assertPublicNoticeDetail(publicDetailPath, "수정한 공지", "수정한 공지 본문", FIRST_PUBLISHED_AT);

    changeStatus(admin, csrf, noticeId, "DRAFT").andExpect(status().isOk());
    assertPublicNoticeOrder(laterPublishedNoticeId);
    mvc.perform(get(publicDetailPath).secure(true)).andExpect(status().isNotFound());

    // 비교 공지보다 늦게 재게시해도 최초 게시 시각이 더 이른 공지는 뒤에 표시된다.
    doReturn(FIRST_PUBLISHED_AT.plusSeconds(120)).when(clock).instant();
    changeStatus(admin, csrf, noticeId, "PUBLISHED").andExpect(status().isOk());
    assertPublicNoticeOrder(laterPublishedNoticeId, noticeId)
        .andExpect(jsonPath("$.data.notices[0].firstPublishedAt").value(laterPublishedAt.toString()))
        .andExpect(jsonPath("$.data.notices[1].firstPublishedAt").value(FIRST_PUBLISHED_AT.toString()))
        .andExpect(jsonPath("$.data.notices[1].title").value("수정한 공지"));
    assertPublicNoticeDetail(publicDetailPath, "수정한 공지", "수정한 공지 본문", FIRST_PUBLISHED_AT);

    mvc.perform(withCsrf(delete(PATH + "/{noticeId}", noticeId), admin, csrf)).andExpect(status().isNoContent());
    assertPublicNoticeOrder(laterPublishedNoticeId);
    mvc.perform(get(publicDetailPath).secure(true)).andExpect(status().isNotFound());
  }

  private ResultActions assertPublicNoticeOrder(long... noticeIds) throws Exception {
    var response = mvc.perform(get(PUBLIC_PATH).secure(true)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(noticeIds.length))
        .andExpect(jsonPath("$.data.notices.length()").value(noticeIds.length));
    for (int index = 0; index < noticeIds.length; index++) {
      response.andExpect(jsonPath("$.data.notices[" + index + "].noticeId").value(noticeIds[index]));
    }
    return response;
  }

  private void assertPublicNoticeDetail(String path, String title, String body, Instant firstPublishedAt)
      throws Exception {
    mvc.perform(get(path).secure(true)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.title").value(title))
        .andExpect(jsonPath("$.data.body").value(body))
        .andExpect(jsonPath("$.data.firstPublishedAt").value(firstPublishedAt.toString()));
  }

  @Test
  void sendsStompAnnouncementOnlyAfterPublicationCommits() throws Exception {
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    long noticeId = createNotice(admin, csrf, CREATE_BODY);
    var guest = guestCookie("실시간 공지 독자");
    var frames = new LinkedBlockingQueue<JsonNode>();
    var headers = new WebSocketHttpHeaders();
    headers.add(HttpHeaders.COOKIE, guest.getName() + "=" + guest.getValue());
    var stomp = new WebSocketStompClient(new StandardWebSocketClient());
    try {
      var session = stomp.connectAsync("ws://localhost:" + port + "/ws-stomp", headers,
          new StompHeaders(), new StompSessionHandlerAdapter() {}).get(5, SECONDS);
      try {
        session.subscribe(NoticePublished.DESTINATION, new StompFrameHandler() {
          @Override
          public Type getPayloadType(StompHeaders headers) {
            return byte[].class;
          }

          @Override
          public void handleFrame(StompHeaders headers, Object payload) {
            frames.add(objectMapper.readTree((byte[]) payload));
          }
        });
        var messageHeaders = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        messageHeaders.setDestination(NoticePublished.DESTINATION);
        var message = MessageBuilder.createMessage(new byte[0], messageHeaders.getMessageHeaders());
        await().atMost(5, SECONDS).until(() ->
            !stompBroker.getSubscriptionRegistry().findSubscriptions(message).isEmpty());

        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
          noticeService.changeStatus(noticeId, NoticeStatus.PUBLISHED);
          transaction.setRollbackOnly();
        });
        assertThat(frames.poll(250, MILLISECONDS)).as("rolled back publication").isNull();

        changeStatus(admin, csrf, noticeId, "PUBLISHED").andExpect(status().isOk());
        var first = frames.poll(5, SECONDS);
        assertThat(first).isNotNull();
        assertThat(first.path("noticeId").asLong()).isEqualTo(noticeId);
        assertThat(Instant.parse(first.path("publishedAt").asString())).isEqualTo(FIRST_PUBLISHED_AT);
        mvc.perform(get(PUBLIC_PATH)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.liveUpdates").value(true));

        doReturn(FIRST_PUBLISHED_AT.plusSeconds(60)).when(clock).instant();
        changeStatus(admin, csrf, noticeId, "PUBLISHED").andExpect(status().isOk());
        changeStatus(admin, csrf, noticeId, "DRAFT").andExpect(status().isOk());
        assertThat(frames.poll(250, MILLISECONDS)).as("unchanged status or draft").isNull();

        changeStatus(admin, csrf, noticeId, "PUBLISHED").andExpect(status().isOk());
        var republished = frames.poll(5, SECONDS);
        assertThat(republished).isNotNull();
        assertThat(republished.path("noticeId").asLong()).isEqualTo(noticeId);
        assertThat(Instant.parse(republished.path("publishedAt").asString()))
            .isEqualTo(FIRST_PUBLISHED_AT.plusSeconds(60));
        assertThat(broadcastCount(noticeId)).isEqualTo(1L);
      } finally {
        if (session.isConnected()) {
          session.disconnect();
        }
      }
    } finally {
      stomp.stop();
    }
  }

  @Test
  void publishesOneBroadcastAndTracksEachGuestsReadStatus() throws Exception {
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    long noticeId = createNotice(admin, csrf, CREATE_BODY);
    var reader = guestCookie("공지 받은 독자");
    var other = guestCookie("공지 받은 다른 독자");
    String inbox = "/api/v1/notifications";

    var rollback = new TransactionTemplate(transactions);
    var outside = new TransactionTemplate(transactions);
    outside.setPropagationBehaviorName("PROPAGATION_REQUIRES_NEW");
    rollback.executeWithoutResult(transaction -> {
      noticeService.changeStatus(noticeId, NoticeStatus.PUBLISHED);
      assertThat(broadcastCount(noticeId)).isEqualTo(1L);
      long visibleBeforeCommit = outside.execute(ignored -> broadcastCount(noticeId));
      assertThat(visibleBeforeCommit).isZero();
      transaction.setRollbackOnly();
    });
    assertThat(broadcastCount(noticeId)).isZero();

    long guestId = authService.validateHttpSession(reader.getValue());
    rollback.executeWithoutResult(ignored -> jdbc.update("""
        INSERT INTO guest_notification (guest_id, type, source_id, created_at) VALUES (?, 'INQUIRY_RECEIVED', ?, ?)
        """, guestId, Long.MAX_VALUE, FIRST_PUBLISHED_AT.atOffset(ZoneOffset.UTC)));
    changeStatus(admin, csrf, noticeId, "PUBLISHED").andExpect(status().isOk());
    long id = jdbc.queryForObject("SELECT id FROM notice_broadcast_notification WHERE notice_id = ?", Long.class, noticeId);
    mvc.perform(get(inbox).param("size", "1").cookie(reader)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.hasNext").value(true))
        .andExpect(jsonPath("$.data.notifications[0].notificationId").value(id))
        .andExpect(jsonPath("$.data.notifications[0].type").value("NOTICE_PUBLISHED"))
        .andExpect(jsonPath("$.data.notifications[0].source.noticeId").value(noticeId));
    mvc.perform(get(inbox).param("size", "1").param("page", "1").cookie(reader)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.hasNext").value(false))
        .andExpect(jsonPath("$.data.notifications[0].type").value("INQUIRY_RECEIVED"));
    mvc.perform(get(inbox + "/unread-count").cookie(reader)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.unreadCount").value(2));

    String markRead = inbox + "/" + id + "/read";
    mvc.perform(put(markRead).cookie(reader)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.readAt").value(FIRST_PUBLISHED_AT.toString()));
    doReturn(FIRST_PUBLISHED_AT.plusSeconds(60)).when(clock).instant();
    mvc.perform(put(markRead).cookie(reader)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.readAt").value(FIRST_PUBLISHED_AT.toString()));
    mvc.perform(get(inbox + "/unread-count").cookie(reader)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.unreadCount").value(1));
    mvc.perform(get(inbox + "/unread-count").cookie(other)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.unreadCount").value(1));
    mvc.perform(get(inbox).cookie(other)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.notifications[0].readAt").value(nullValue()));

    mvc.perform(withCsrf(patch(PATH + "/{noticeId}", noticeId), admin, csrf)
        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"수정된 공지\"}")).andExpect(status().isOk());
    changeStatus(admin, csrf, noticeId, "DRAFT").andExpect(status().isOk());
    mvc.perform(get(inbox).cookie(other)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.notifications[0].source").value(nullValue()));
    changeStatus(admin, csrf, noticeId, "PUBLISHED").andExpect(status().isOk());
    changeStatus(admin, csrf, noticeId, "PUBLISHED").andExpect(status().isOk());
    assertThat(broadcastCount(noticeId)).isEqualTo(1L);
    mvc.perform(get(inbox).cookie(reader)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.notifications[0].notificationId").value(id))
        .andExpect(jsonPath("$.data.notifications[0].readAt").value(FIRST_PUBLISHED_AT.toString()));

    // 테스트 계정은 유효한 상태로 두고 공용 알림만 정확한 만료 경계에 맞춘다.
    rollback.executeWithoutResult(ignored -> jdbc.update(
        "UPDATE notice_broadcast_notification SET created_at = ? WHERE id = ?",
        FIRST_PUBLISHED_AT.plusSeconds(60).minus(90, ChronoUnit.DAYS).atOffset(ZoneOffset.UTC), id));
    mvc.perform(put(markRead).cookie(other)).andExpect(status().isNotFound());
    mvc.perform(get(inbox + "/unread-count").cookie(other)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.unreadCount").value(0));
    notificationCleanup.deleteExpiredNotifications();
    assertThat(broadcastCount(noticeId)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM notice_broadcast_read WHERE notification_id = ?", Long.class, id))
        .isZero();
    changeStatus(admin, csrf, noticeId, "DRAFT").andExpect(status().isOk());
    changeStatus(admin, csrf, noticeId, "PUBLISHED").andExpect(status().isOk());
    assertThat(broadcastCount(noticeId)).isZero();
  }

  private long broadcastCount(long noticeId) {
    return jdbc.queryForObject("SELECT count(*) FROM notice_broadcast_notification WHERE notice_id = ?", Long.class, noticeId);
  }

  private Cookie guestCookie(String nickname) {
    return new Cookie("guestId", guestService.guestSignUp(new GuestSignUpRequest(nickname, null, null)));
  }

  private long createNotice(MockHttpSession admin, CsrfHeader csrf, String body) throws Exception {
    var response = mvc.perform(withCsrf(post(PATH), admin, csrf).contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.data.status").value("DRAFT"))
        .andExpect(jsonPath("$.data.firstPublishedAt").value(nullValue()))
        .andReturn().getResponse();
    return objectMapper.readTree(response.getContentAsByteArray()).path("data").path("noticeId").asLong();
  }

  private ResultActions changeStatus(MockHttpSession admin, CsrfHeader csrf, long noticeId, String status) throws Exception {
    return mvc.perform(withCsrf(patch(PATH + "/{noticeId}/status", noticeId), admin, csrf)
        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(Map.of("status", status))));
  }

  private long signUp(String nickname) {
    String token = guestService.guestSignUp(new GuestSignUpRequest(nickname, null, null));
    return authService.validateHttpSession(token);
  }

  private MockHttpSession loginManager() throws Exception {
    String loginId = MANAGER_LOGIN_ID + "-" + UUID.randomUUID().toString().substring(0, 8);
    var manager = OperatorAccount.createManager(signUp("공지 매니저"));
    manager.registerManagerCredentials(loginId, passwordEncoder.encode(OPERATOR_PASSWORD));
    operatorAccounts.saveAndFlush(manager);
    return login(loginId);
  }

  private MockHttpSession login(String loginId) throws Exception {
    var session = new MockHttpSession();
    var response = mvc.perform(withCsrf(post(AUTH_PATH + "/login"), session, readCsrf(session))
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("loginId", loginId, "password", OPERATOR_PASSWORD))))
        .andExpect(status().isNoContent()).andReturn();
    return (MockHttpSession) response.getRequest().getSession(false);
  }

  private CsrfHeader readCsrf(MockHttpSession session) throws Exception {
    var response = mvc.perform(get(AUTH_PATH + "/csrf").secure(true).session(session))
        .andExpect(status().isOk()).andReturn().getResponse();
    var data = objectMapper.readTree(response.getContentAsByteArray()).path("data");
    return new CsrfHeader(data.path("headerName").asString(), data.path("token").asString());
  }

  private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request, MockHttpSession session,
      CsrfHeader csrf) {
    return request.secure(true).session(session).header(csrf.name(), csrf.token());
  }

  private static String jdbcUrl() {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class NoticeClockConfiguration {

    @Bean
    @Primary
    Clock noticeTestClock() {
      return Clock.fixed(FIRST_PUBLISHED_AT, ZoneOffset.UTC);
    }
  }

  private record CsrfHeader(String name, String token) {
  }

  private record WriteRequest(HttpMethod method, String path, String body) {

    MockHttpServletRequestBuilder build(MockHttpSession session) {
      return request(method, path).secure(true).session(session).contentType(MediaType.APPLICATION_JSON).content(body);
    }
  }
}
