package kkagong.be.domain.admin.controller;

import static java.util.concurrent.TimeUnit.SECONDS;
import static kkagong.be.domain.notification.enums.GuestNotificationType.SANCTION_APPLIED;
import static kkagong.be.domain.notification.enums.GuestNotificationType.SANCTION_RELEASED;
import static kkagong.be.domain.sanction.enums.GuestAccessScope.FULL_ACCESS;
import static kkagong.be.domain.sanction.enums.GuestAccessScope.PRIVATE_STUDY;
import static kkagong.be.domain.sanction.enums.GuestAccessScope.RESTRICTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.lang.reflect.Type;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import kkagong.be.domain.admin.dto.response.AdminGuestSanctionHistoryResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestSanctionHistoryResponse.AuditItem;
import kkagong.be.domain.admin.dto.response.AdminGuestSanctionReleaseResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestSanctionResponse;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.service.AuthService;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.domain.notification.GuestNotificationTestSupport;
import kkagong.be.domain.notification.service.GuestNotificationCleanupScheduler;
import kkagong.be.domain.sanction.entity.GuestSanctionAudit.Action;
import kkagong.be.domain.sanction.enums.GuestAccessScope;
import kkagong.be.domain.sanction.enums.GuestSanctionType;
import kkagong.be.domain.sanction.service.GuestSanctionExpirationScheduler;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.room.RoomParticipant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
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
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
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
    "server.address=127.0.0.1",
    "spring.jpa.show-sql=false",
    "kkagong.guest.expiration-cleanup-cron=-",
    "kkagong.guest.access-ip-cleanup-cron=-",
    "kkagong.admin.moderation-audit-cleanup-cron=-",
    "kkagong.notification.expiration-cleanup-cron=-",
    "kkagong.sanction.expiration-notification-interval-ms=3600000"
})
@AutoConfigureMockMvc
@ActiveProfiles("postgresql")
@Import({AdminGuestSanctionPostgresIntegrationTest.SanctionClockConfiguration.class, GuestNotificationTestSupport.class})
class AdminGuestSanctionPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final String SCHEMA = "admin_sanction_test_" + UUID.randomUUID().toString().replace("-", "");
  private static final String GUESTS_PATH = "/api/v1/admin/guests";
  private static final String PATH = GUESTS_PATH + "/{guestId}/sanctions";
  private static final String RELEASE_PATH = PATH + "/{sanctionId}/release";
  private static final String HISTORY_PATH = "/api/v1/admin/sanctions/history";
  private static final String AUTH_PATH = "/api/v1/admin/auth";
  private static final String TIMER_PATH = "/api/v1/timer";
  private static final String ADMIN_LOGIN_ID = "sanction-initial-admin";
  private static final String OPERATOR_PASSWORD = "sanction-test-password";
  private static final String REASON = "공동 카페 이용 방해 확인";
  private static final String RELEASE_REASON = "검토 결과 이용 제한 해제";
  private static final Instant APPLIED_AT = Instant.now().truncatedTo(ChronoUnit.SECONDS).plusNanos(123_456_000);
  private static final Instant EXPIRES_AT = APPLIED_AT.plusSeconds(3600);
  private static final Instant RELEASED_AT = APPLIED_AT.plusSeconds(60);

  @LocalServerPort
  private int port;

  @MockitoSpyBean(name = "sanctionTestClock")
  private Clock sanctionTestClock;

  @Autowired
  private MockMvc mvc;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @Autowired
  private GuestService guestService;

  @Autowired
  private AuthService authService;

  @Autowired
  private PasswordEncoder passwordEncoder;

  @Autowired
  private OperatorAccountRepository operatorAccounts;

  @Autowired
  private RoomManager roomManager;

  @Autowired
  private ObjectMapper objectMapper;

  @Autowired
  private GuestNotificationTestSupport notifications;

  @Autowired
  private GuestSanctionExpirationScheduler expirationScheduler;

  @Autowired
  private GuestNotificationCleanupScheduler notificationCleanup;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", AdminGuestSanctionPostgresIntegrationTest::jdbcUrl);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
    registry.add("kkagong.admin.bootstrap.login-id", () -> ADMIN_LOGIN_ID);
    registry.add("kkagong.admin.bootstrap.password", () -> OPERATOR_PASSWORD);
  }

  @BeforeEach
  void clearSanctions() {
    transaction().executeWithoutResult(ignored -> {
      jdbc.update("DELETE FROM guest_sanction_audit");
      jdbc.update("DELETE FROM guest_sanction");
    });
  }

  @AfterAll
  static void dropTestSchema() {
    var cleanup = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  @DisplayName("관리자가 무기한 전체 제한을 등록하면 201 응답과 제재·적용 감사가 저장된다")
  void createsAdminSanctionAndApplyAudit() throws Exception {
    long guestId = signUp("제재 대상");
    var admin = login(ADMIN_LOGIN_ID);

    var response = createSanction(admin, readCsrf(admin), guestId,
        sanctionBody(GuestSanctionType.FULL_SERVICE_RESTRICTION, null, null));

    assertThat(response).isEqualTo(new AdminGuestSanctionResponse(response.sanctionId(), guestId, null,
        GuestSanctionType.FULL_SERVICE_RESTRICTION, APPLIED_AT, null, null));
    assertThat(readSanction(response.sanctionId())).isEqualTo(response);
    assertApplyAudit(response.sanctionId(), adminOperatorId(), OperatorRole.ADMIN);
    notifications.assertOnlyRecipient(SANCTION_APPLIED, response.sanctionId(), guestId);
  }

  @Test
  @DisplayName("이용자 목록은 문의 여부와 가장 강한 유효 제한을 함께 필터링하고 전체 건수도 일치한다")
  void filtersGuestListByInquiryAndEffectiveSanctionStatus() throws Exception {
    long overlapping = signUp("목록필터 중첩");
    long full = signUp("목록필터 전체");
    long shared = signUp("목록필터 공동");
    long ended = signUp("목록필터 만료");
    long warning = signUp("목록필터 경고");
    long noInquiry = signUp("목록필터 미문의");
    var now = APPLIED_AT.atOffset(ZoneOffset.UTC);
    var earlier = now.minusMinutes(1);

    transaction().executeWithoutResult(ignored -> {
      jdbc.update("""
          INSERT INTO inquiry (guest_id, title, body)
          VALUES (?, '첫 문의', '본문'), (?, '둘째 문의', '본문'), (?, '문의', '본문'),
                 (?, '문의', '본문'), (?, '문의', '본문')
          """, overlapping, overlapping, full, shared, ended);
      insertListSanction(overlapping, GuestSanctionType.FULL_SERVICE_RESTRICTION, earlier, null, null);
      insertListSanction(overlapping, GuestSanctionType.SHARED_ROOM_RESTRICTION, earlier, null, null);
      insertListSanction(full, GuestSanctionType.FULL_SERVICE_RESTRICTION, earlier, now.plusHours(1), null);
      insertListSanction(shared, GuestSanctionType.SHARED_ROOM_RESTRICTION, earlier, null, null);
      // 정확히 만료 시각에 도달한 제한과 이미 해제된 제한은 유효 범위 계산에서 제외한다.
      insertListSanction(ended, GuestSanctionType.FULL_SERVICE_RESTRICTION, earlier, now, null);
      insertListSanction(ended, GuestSanctionType.SHARED_ROOM_RESTRICTION, earlier, null, now);
      insertListSanction(warning, GuestSanctionType.WARNING, earlier, null, null);
      insertListSanction(noInquiry, GuestSanctionType.FULL_SERVICE_RESTRICTION, earlier, null, null);
    });
    var admin = login(ADMIN_LOGIN_ID);

    // 문의나 제한이 여러 건이어도 두 페이지에 대상 게스트가 각각 한 번만 나온다.
    mvc.perform(filteredGuests(admin, true, RESTRICTED).param("size", "1"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(2))
        .andExpect(jsonPath("$.data.totalPages").value(2))
        .andExpect(jsonPath("$.data.guests[0].guestId").value(full));
    mvc.perform(filteredGuests(admin, true, RESTRICTED).param("size", "1").param("page", "1"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(2))
        .andExpect(jsonPath("$.data.guests[0].guestId").value(overlapping));
    mvc.perform(filteredGuests(admin, true, PRIVATE_STUDY))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.guests[0].guestId").value(shared));
    mvc.perform(filteredGuests(admin, true, FULL_ACCESS).param("guestId", Long.toString(ended)))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.guests[0].guestId").value(ended));
    mvc.perform(filteredGuests(admin, false, FULL_ACCESS))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.guests[0].guestId").value(warning));
    mvc.perform(filteredGuests(admin, false, RESTRICTED))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.guests[0].guestId").value(noInquiry));
  }

  private MockHttpServletRequestBuilder filteredGuests(MockHttpSession admin, boolean hasInquiry, GuestAccessScope scope) {
    return get(GUESTS_PATH).secure(true).session(admin).param("nickname", "목록필터")
        .param("hasInquiry", Boolean.toString(hasInquiry)).param("sanctionStatus", scope.name());
  }

  private void insertListSanction(long guestId, GuestSanctionType type, OffsetDateTime appliedAt,
      OffsetDateTime expiresAt, OffsetDateTime releasedAt) {
    jdbc.update("""
        INSERT INTO guest_sanction (guest_id, type, applied_at, expires_at, released_at, release_observed_at)
        VALUES (?, ?, ?, ?, ?, ?)
        """, guestId, type.name(), appliedAt, expiresAt, releasedAt, releasedAt);
  }

  @ParameterizedTest
  @EnumSource(value = GuestSanctionType.class, names = {"WARNING", "ROOM_KICK", "SHARED_ROOM_RESTRICTION"})
  @DisplayName("담당 매니저가 허용된 조치를 등록하면 신고와 적용 감사가 함께 저장된다")
  void createsAllowedManagerSanctions(GuestSanctionType type) throws Exception {
    long guestId = signUp("제재 대상");
    String loginId = "sanction-manager-" + type.name();
    long managerId = registerManager(loginId);
    long reportId = insertReviewingReport(guestId, managerId);
    var manager = login(loginId);
    var csrf = readCsrf(manager);
    Instant expiresAt = type == GuestSanctionType.SHARED_ROOM_RESTRICTION ? EXPIRES_AT : null;
    UUID participationId = type == GuestSanctionType.ROOM_KICK ? UUID.randomUUID() : null;
    if (participationId != null) {
      long roomId = roomManager.generateRoom().getRoomId();
      roomManager.addParticipation(new RoomParticipant(participationId, guestId, roomId, 0, APPLIED_AT));
    }

    try {
      var response = createSanction(manager, csrf, guestId, sanctionBody(type, expiresAt, reportId));

      assertThat(response).isEqualTo(new AdminGuestSanctionResponse(response.sanctionId(), guestId, reportId,
          type, APPLIED_AT, expiresAt, participationId));
      assertThat(readSanction(response.sanctionId())).isEqualTo(response);
      assertApplyAudit(response.sanctionId(), managerId, OperatorRole.MANAGER);
      notifications.assertOnlyRecipient(SANCTION_APPLIED, response.sanctionId(), guestId);
    } finally {
      roomManager.removeParticipation(guestId);
    }
  }

  @Test
  @DisplayName("매니저의 신고 없는 요청과 무기한 공동 카페 제한·전체 서비스 제한은 403이다")
  void rejectsManagerSanctionsOutsidePermittedScope() throws Exception {
    long guestId = signUp("제재 대상");
    String loginId = "sanction-scope-manager";
    long managerId = registerManager(loginId);
    long reportId = insertReviewingReport(guestId, managerId);
    var manager = login(loginId);
    var csrf = readCsrf(manager);

    mvc.perform(sanctionRequest(manager, csrf, guestId, sanctionBody(GuestSanctionType.WARNING, null, null)))
        .andExpect(status().isForbidden());
    mvc.perform(sanctionRequest(manager, csrf, guestId,
            sanctionBody(GuestSanctionType.SHARED_ROOM_RESTRICTION, null, reportId)))
        .andExpect(status().isForbidden());
    mvc.perform(sanctionRequest(manager, csrf, guestId,
            sanctionBody(GuestSanctionType.FULL_SERVICE_RESTRICTION, EXPIRES_AT, reportId)))
        .andExpect(status().isForbidden());
    assertNoSanctionsOrAudits();
  }

  @Test
  @DisplayName("비담당 매니저, 처리 완료 신고를 연결한 매니저, 대상이 다른 신고를 연결한 운영자는 403이다")
  void rejectsReportAssigneeOrTargetMismatch() throws Exception {
    long guestId = signUp("제재 대상");
    long otherGuestId = signUp("다른 대상");
    String loginId = "sanction-report-manager";
    long managerId = registerManager(loginId);
    long assignedReportId = insertReviewingReport(guestId, managerId);
    long otherReportId = insertReviewingReport(guestId, adminOperatorId());
    var admin = login(ADMIN_LOGIN_ID);
    var manager = login(loginId);
    var managerCsrf = readCsrf(manager);
    var managerReportBody = sanctionBody(GuestSanctionType.WARNING, null, assignedReportId);

    mvc.perform(sanctionRequest(manager, managerCsrf, guestId,
            sanctionBody(GuestSanctionType.WARNING, null, otherReportId)))
        .andExpect(status().isForbidden());
    mvc.perform(sanctionRequest(manager, managerCsrf, otherGuestId, managerReportBody))
        .andExpect(status().isForbidden());
    mvc.perform(sanctionRequest(admin, readCsrf(admin), otherGuestId, managerReportBody))
        .andExpect(status().isForbidden());

    transaction().executeWithoutResult(ignored -> jdbc.update("""
        UPDATE report SET status = 'RESOLVED', result_type = 'NO_ACTION', resolved_at = ? WHERE id = ?
        """, APPLIED_AT.atOffset(ZoneOffset.UTC), assignedReportId));
    mvc.perform(sanctionRequest(manager, managerCsrf, guestId, managerReportBody))
        .andExpect(status().isForbidden());
    assertNoSanctionsOrAudits();
  }

  @Test
  @DisplayName("CSRF 토큰이 없거나 다른 세션의 토큰이면 403이고 제재가 저장되지 않는다")
  void rejectsMissingOrMismatchedCsrf() throws Exception {
    long guestId = signUp("제재 대상");
    var admin = login(ADMIN_LOGIN_ID);
    readCsrf(admin);
    var otherSessionCsrf = readCsrf(new MockHttpSession());
    var body = sanctionBody(GuestSanctionType.WARNING, null, null);

    mvc.perform(sanctionRequest(admin, guestId, body)).andExpect(status().isForbidden());
    mvc.perform(sanctionRequest(admin, otherSessionCsrf, guestId, body)).andExpect(status().isForbidden());
    assertNoSanctionsOrAudits();
  }

  @Test
  @DisplayName("적용 시각 이하의 만료 시각과 경고에 포함된 만료 시각은 400이다")
  void rejectsInvalidExpiration() throws Exception {
    long guestId = signUp("제재 대상");
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);

    mvc.perform(sanctionRequest(admin, csrf, guestId,
            sanctionBody(GuestSanctionType.SHARED_ROOM_RESTRICTION, APPLIED_AT, null)))
        .andExpect(status().isBadRequest());
    mvc.perform(sanctionRequest(admin, csrf, guestId,
            sanctionBody(GuestSanctionType.FULL_SERVICE_RESTRICTION, APPLIED_AT.minusSeconds(1), null)))
        .andExpect(status().isBadRequest());
    mvc.perform(sanctionRequest(admin, csrf, guestId, sanctionBody(GuestSanctionType.WARNING, EXPIRES_AT, null)))
        .andExpect(status().isBadRequest());
    assertNoSanctionsOrAudits();
  }

  @Test
  @DisplayName("적용 감사의 커밋이 실패하면 제재 행도 롤백된다")
  void rollsBackSanctionWhenAuditCannotCommit() throws Exception {
    long guestId = signUp("감사 검증 대상");
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);

    transaction().executeWithoutResult(ignored -> {
      // 제재와 감사 INSERT가 모두 실행된 뒤 커밋 시점에서 실패하도록 지연 FK를 추가한다.
      jdbc.execute("CREATE TABLE sanction_audit_test_allowed (sanction_id BIGINT PRIMARY KEY)");
      jdbc.execute("""
          ALTER TABLE guest_sanction_audit ADD CONSTRAINT reject_test_guest_sanction_audit
          FOREIGN KEY (sanction_id) REFERENCES sanction_audit_test_allowed (sanction_id)
          DEFERRABLE INITIALLY DEFERRED NOT VALID
          """);
    });
    try {
      var result = mvc.perform(sanctionRequest(admin, csrf, guestId,
              sanctionBody(GuestSanctionType.WARNING, null, null)))
          .andExpect(status().isInternalServerError()).andReturn();
      assertThat(result.getResolvedException()).rootCause().isInstanceOfSatisfying(SQLException.class, failure -> {
        assertThat(failure.getSQLState()).isEqualTo("23503");
        assertThat(failure.getMessage()).contains("reject_test_guest_sanction_audit");
      });
      assertNoSanctionsOrAudits();
      notifications.assertNoNotification(SANCTION_APPLIED, guestId);
    } finally {
      transaction().executeWithoutResult(ignored -> {
        jdbc.execute("ALTER TABLE guest_sanction_audit DROP CONSTRAINT reject_test_guest_sanction_audit");
        jdbc.execute("DROP TABLE sanction_audit_test_allowed");
      });
    }
  }

  @Test
  @DisplayName("관리자와 유효한 CSRF 및 사유가 있어야 제재를 해제하고 감사 이력을 남긴다")
  void requiresAdminCsrfAndReasonToReleaseSanction() throws Exception {
    long guestId = signUp("해제 권한 대상");
    var admin = login(ADMIN_LOGIN_ID);
    var adminCsrf = readCsrf(admin);
    var sanction = createSanction(admin, adminCsrf, guestId,
        sanctionBody(GuestSanctionType.SHARED_ROOM_RESTRICTION, null, null));
    long sanctionId = sanction.sanctionId();
    registerManager("sanction-release-manager");
    var manager = login("sanction-release-manager");
    var managerCsrf = readCsrf(manager);
    var anonymous = new MockHttpSession();
    var anonymousCsrf = readCsrf(anonymous);
    var body = Map.of("reason", RELEASE_REASON);

    mvc.perform(releaseRequest(anonymous, anonymousCsrf, guestId, sanctionId, body))
        .andExpect(status().isUnauthorized());
    mvc.perform(releaseRequest(manager, managerCsrf, guestId, sanctionId, body))
        .andExpect(status().isForbidden());
    mvc.perform(releaseRequest(admin, guestId, sanctionId, body))
        .andExpect(status().isForbidden());
    mvc.perform(releaseRequest(admin, managerCsrf, guestId, sanctionId, body))
        .andExpect(status().isForbidden());
    for (var invalidBody : List.of(Map.<String, String>of(), Map.of("reason", " \t "))) {
      mvc.perform(releaseRequest(admin, adminCsrf, guestId, sanctionId, invalidBody))
          .andExpect(status().isBadRequest());
    }
    assertThat(readReleasedAt(sanctionId)).isNull();
    assertApplyAudit(sanctionId, adminOperatorId(), OperatorRole.ADMIN);

    doReturn(RELEASED_AT).when(sanctionTestClock).instant();
    var released = releaseSanction(admin, adminCsrf, guestId, sanctionId);
    assertThat(released).isEqualTo(new AdminGuestSanctionReleaseResponse(
        sanctionId, guestId, GuestSanctionType.SHARED_ROOM_RESTRICTION, RELEASED_AT));
    assertReleasedSanction(sanctionId, RELEASED_AT);
  }

  @Test
  @DisplayName("수동 해제로 실제 이용 범위가 넓어질 때만 해제 알림을 저장한다")
  void notifiesManualReleaseOnlyWhenEffectiveAccessImproves() throws Exception {
    long guestId = signUp("수동 해제 알림");
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    var full = sanctionBody(GuestSanctionType.FULL_SERVICE_RESTRICTION, null, null);
    long firstFull = createSanction(admin, csrf, guestId, full).sanctionId();
    long secondFull = createSanction(admin, csrf, guestId, full).sanctionId();
    long shared = createSanction(admin, csrf, guestId,
        sanctionBody(GuestSanctionType.SHARED_ROOM_RESTRICTION, EXPIRES_AT, null)).sanctionId();

    doReturn(RELEASED_AT).when(sanctionTestClock).instant();
    releaseSanction(admin, csrf, guestId, firstFull);
    notifications.assertNoNotification(SANCTION_RELEASED, guestId);

    releaseSanction(admin, csrf, guestId, secondFull);
    assertReleaseNotification(guestId, secondFull, PRIVATE_STUDY, RELEASED_AT);

    releaseSanction(admin, csrf, guestId, shared);
    assertReleaseNotification(guestId, shared, FULL_ACCESS, RELEASED_AT);
    assertThat(releaseNotificationSources(guestId)).containsExactly(secondFull, shared);
  }

  @ParameterizedTest
  @EnumSource(value = GuestSanctionType.class, names = {"SHARED_ROOM_RESTRICTION", "FULL_SERVICE_RESTRICTION"})
  @DisplayName("수동 해제 커밋 전에 다른 제한이 만료되면 커밋 후 복구된 범위를 한 번만 알린다")
  void notifiesActualAccessWhenAnotherRestrictionExpiresBeforeManualReleaseCommits(GuestSanctionType expiringType)
      throws Exception {
    var guest = signUpGuest("해제 경합 대상");
    long guestId = guest.guestId();
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    long manual = createSanction(admin, csrf, guestId,
        sanctionBody(GuestSanctionType.FULL_SERVICE_RESTRICTION, null, null)).sanctionId();
    long automatic = createSanction(admin, csrf, guestId, sanctionBody(expiringType, EXPIRES_AT, null)).sanctionId();
    notifications.assertOnlyRecipient(SANCTION_APPLIED, automatic, guestId);

    Instant committedAt = EXPIRES_AT.plusSeconds(1);
    releaseWithExpirationWaiting(guest, admin, csrf, manual, committedAt, status().isForbidden());

    expirationScheduler.notifyExpiredRestrictions();
    assertReleasedSanction(manual, RELEASED_AT);
    assertReleaseNotification(guestId, manual, FULL_ACCESS, committedAt);
    assertThat(releaseNotificationSources(guestId)).containsExactly(manual);
    mvc.perform(get("/api/v1/notifications").secure(true).cookie(guest.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.notifications[0].type").value(SANCTION_RELEASED.name()))
        .andExpect(jsonPath("$.data.notifications[0].source.accessScopeAfterRelease").value(FULL_ACCESS.name()));
  }

  @Test
  @DisplayName("전체 제한 자동 만료와 공동 카페 제한 수동 해제가 동시에 반영되면 전체 이용 가능만 알린다")
  void notifiesOnlyFullAccessForManualReleaseAndExpirationAtSameTime() throws Exception {
    var guest = signUpGuest("동시 해제 알림");
    long guestId = guest.guestId();
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    long full = createSanction(admin, csrf, guestId,
        sanctionBody(GuestSanctionType.FULL_SERVICE_RESTRICTION, EXPIRES_AT, null)).sanctionId();
    long shared = createSanction(admin, csrf, guestId,
        sanctionBody(GuestSanctionType.SHARED_ROOM_RESTRICTION, null, null)).sanctionId();
    notifications.assertOnlyRecipient(SANCTION_APPLIED, shared, guestId);

    releaseWithExpirationWaiting(guest, admin, csrf, shared, EXPIRES_AT, status().isOk());
    expirationScheduler.notifyExpiredRestrictions();

    assertReleaseNotification(guestId, full, FULL_ACCESS, EXPIRES_AT);
    assertThat(releaseNotificationSources(guestId)).containsExactly(full);
  }

  @Test
  @DisplayName("같은 시각에 여러 제한이 만료돼도 실제 범위가 바뀔 때 알림은 한 건만 저장된다")
  void notifiesAutomaticExpirationOncePerEffectiveChange() throws Exception {
    long guestId = signUp("만료 알림 대상");
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    var full = sanctionBody(GuestSanctionType.FULL_SERVICE_RESTRICTION, EXPIRES_AT, null);
    long firstFull = createSanction(admin, csrf, guestId, full).sanctionId();
    createSanction(admin, csrf, guestId, full);
    Instant earlyExpiration = EXPIRES_AT.minusSeconds(60);
    createSanction(admin, csrf, guestId,
        sanctionBody(GuestSanctionType.SHARED_ROOM_RESTRICTION, earlyExpiration, null));
    Instant finalExpiration = EXPIRES_AT.plusSeconds(60);
    long shared = createSanction(admin, csrf, guestId,
        sanctionBody(GuestSanctionType.SHARED_ROOM_RESTRICTION, finalExpiration, null)).sanctionId();

    doReturn(EXPIRES_AT.minusNanos(1)).when(sanctionTestClock).instant();
    expirationScheduler.notifyExpiredRestrictions();
    notifications.assertNoNotification(SANCTION_RELEASED, guestId);

    doReturn(EXPIRES_AT).when(sanctionTestClock).instant();
    expirationScheduler.notifyExpiredRestrictions();
    expirationScheduler.notifyExpiredRestrictions();
    assertReleaseNotification(guestId, firstFull, PRIVATE_STUDY, EXPIRES_AT);
    assertThat(releaseNotificationSources(guestId)).containsExactly(firstFull);

    doReturn(finalExpiration.plusSeconds(10)).when(sanctionTestClock).instant();
    expirationScheduler.notifyExpiredRestrictions();
    assertReleaseNotification(guestId, shared, FULL_ACCESS, finalExpiration);
    assertThat(releaseNotificationSources(guestId)).containsExactly(firstFull, shared);
  }

  @Test
  @DisplayName("타인 제재는 404이고 만료된 제한과 중복 해제는 409다")
  void rejectsReleaseForAnotherGuestAndInactiveSanctions() throws Exception {
    long guestId = signUp("기간제 해제 대상");
    long otherGuestId = signUp("다른 해제 대상");
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    var timed = createSanction(admin, csrf, guestId,
        sanctionBody(GuestSanctionType.SHARED_ROOM_RESTRICTION, EXPIRES_AT, null));
    var indefinite = createSanction(admin, csrf, guestId,
        sanctionBody(GuestSanctionType.FULL_SERVICE_RESTRICTION, null, null));
    var warning = createSanction(admin, csrf, guestId, sanctionBody(GuestSanctionType.WARNING, null, null));
    var body = Map.of("reason", RELEASE_REASON);

    mvc.perform(releaseRequest(admin, csrf, otherGuestId, timed.sanctionId(), body))
        .andExpect(status().isNotFound());
    assertThat(readReleasedAt(timed.sanctionId())).isNull();

    doReturn(RELEASED_AT).when(sanctionTestClock).instant();
    releaseSanction(admin, csrf, guestId, indefinite.sanctionId());

    doReturn(EXPIRES_AT).when(sanctionTestClock).instant();
    for (long sanctionId : List.of(timed.sanctionId(), indefinite.sanctionId(), warning.sanctionId())) {
      mvc.perform(releaseRequest(admin, csrf, guestId, sanctionId, body))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.message").value(ErrorCode.GUEST_SANCTION_NOT_ACTIVE.getMessage()));
    }
    assertThat(readReleasedAt(timed.sanctionId())).isNull();
    assertThat(readReleasedAt(warning.sanctionId())).isNull();
    assertApplyAudit(timed.sanctionId(), adminOperatorId(), OperatorRole.ADMIN);
    assertApplyAudit(warning.sanctionId(), adminOperatorId(), OperatorRole.ADMIN);
    assertReleasedSanction(indefinite.sanctionId(), RELEASED_AT);
  }

  @Test
  @DisplayName("해제 감사의 커밋이 실패하면 해제 시각도 롤백된다")
  void rollsBackReleaseWhenAuditCannotCommit() throws Exception {
    long guestId = signUp("해제 감사 검증");
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    var sanction = createSanction(admin, csrf, guestId,
        sanctionBody(GuestSanctionType.SHARED_ROOM_RESTRICTION, EXPIRES_AT, null));
    doReturn(RELEASED_AT).when(sanctionTestClock).instant();

    transaction().executeWithoutResult(ignored -> {
      // 기존 적용 감사는 보존하고 새 해제 감사가 들어간 트랜잭션만 커밋에서 실패시킨다.
      jdbc.execute("CREATE TABLE release_audit_test_allowed (action VARCHAR(8) PRIMARY KEY)");
      jdbc.update("INSERT INTO release_audit_test_allowed (action) VALUES ('APPLY')");
      jdbc.execute("""
          ALTER TABLE guest_sanction_audit ADD CONSTRAINT reject_test_release_audit
          FOREIGN KEY (action) REFERENCES release_audit_test_allowed (action)
          DEFERRABLE INITIALLY DEFERRED
          """);
    });
    try {
      var result = mvc.perform(releaseRequest(admin, csrf, guestId, sanction.sanctionId(),
              Map.of("reason", RELEASE_REASON)))
          .andExpect(status().isInternalServerError()).andReturn();
      assertThat(result.getResolvedException()).rootCause().isInstanceOfSatisfying(SQLException.class, failure -> {
        assertThat(failure.getSQLState()).isEqualTo("23503");
        assertThat(failure.getMessage()).contains("reject_test_release_audit");
      });
      assertThat(readReleasedAt(sanction.sanctionId())).isNull();
      assertApplyAudit(sanction.sanctionId(), adminOperatorId(), OperatorRole.ADMIN);
      notifications.assertNoNotification(SANCTION_RELEASED, guestId);
    } finally {
      transaction().executeWithoutResult(ignored -> {
        jdbc.execute("ALTER TABLE guest_sanction_audit DROP CONSTRAINT reject_test_release_audit");
        jdbc.execute("DROP TABLE release_audit_test_allowed");
      });
    }
    releaseSanction(admin, csrf, guestId, sanction.sanctionId());
    assertReleasedSanction(sanction.sanctionId(), RELEASED_AT);
  }

  @Test
  @DisplayName("90일 만료 배치가 알림을 삭제한 뒤에도 유효한 전체 서비스 제한은 403으로 안내한다")
  void keepsRestrictionNoticeAfterAppliedNotificationExpires() throws Exception {
    var guest = signUpGuest("장기 제한 안내");
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    Instant notificationExpiresAt = APPLIED_AT.plus(90, ChronoUnit.DAYS);
    Instant sanctionExpiresAt = notificationExpiresAt.plus(1, ChronoUnit.DAYS);

    // 게스트 보관 기한을 연장해 알림이 만료되는 시점에도 본인 쿠키로 인증할 수 있게 한다.
    var retentionExpiresAt = LocalDateTime.ofInstant(sanctionExpiresAt.plus(1, ChronoUnit.DAYS), ZoneId.systemDefault());
    mvc.perform(patch("/api/v1/admin/guests/{guestId}/retention", guest.guestId()).secure(true).session(admin)
            .header(csrf.name(), csrf.token()).contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("expiresAt", retentionExpiresAt, "reason", "보관 기한 연장"))))
        .andExpect(status().isOk());

    long sanctionId = createSanction(admin, csrf, guest.guestId(),
        sanctionBody(GuestSanctionType.FULL_SERVICE_RESTRICTION, sanctionExpiresAt, null)).sanctionId();
    notifications.assertOnlyRecipient(SANCTION_APPLIED, sanctionId, guest.guestId());

    doReturn(notificationExpiresAt).when(sanctionTestClock).instant();
    notificationCleanup.deleteExpiredNotifications();
    notifications.assertNoNotification(SANCTION_APPLIED, guest.guestId());

    mvc.perform(get(TIMER_PATH).secure(true).cookie(guest.cookie())).andExpect(status().isForbidden())
        .andExpect(jsonPath("$.message").value(ErrorCode.FULL_SERVICE_RESTRICTED.getMessage()))
        .andExpect(jsonPath("$.data.reasonCode").value(ErrorCode.FULL_SERVICE_RESTRICTED.name()))
        .andExpect(jsonPath("$.data.expiresAt").value(sanctionExpiresAt.toString()));

    doReturn(sanctionExpiresAt).when(sanctionTestClock).instant();
    mvc.perform(get(TIMER_PATH).secure(true).cookie(guest.cookie())).andExpect(status().isOk());
  }

  @Test
  @DisplayName("전체 제한을 해제해도 공동 카페 제한은 유지되고 타이머는 수동으로 재개한다")
  void resumesTimerManuallyAfterFullServiceReleaseWhileSharedRoomRestrictionRemains() throws Exception {
    GuestSession guest = signUpGuest("전체제재 해제");
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    WebSocketStompClient stomp = new WebSocketStompClient(new StandardWebSocketClient());
    try {
      mvc.perform(post(TIMER_PATH + "/actions").secure(true).cookie(guest.cookie())
              .contentType(MediaType.APPLICATION_JSON).content("""
                  {"action":"START"}
                  """))
          .andExpect(status().isOk());
      var running = readTimer(guest);
      String intervalId = running.path("intervalId").asString();
      Instant endsAt = Instant.parse(running.path("endsAt").asString());
      createSanction(admin, csrf, guest.guestId(),
          sanctionBody(GuestSanctionType.SHARED_ROOM_RESTRICTION, null, null));
      Instant suspendedAt = APPLIED_AT.plusSeconds(45);
      doReturn(suspendedAt).when(sanctionTestClock).instant();
      var full = createSanction(admin, csrf, guest.guestId(),
          sanctionBody(GuestSanctionType.FULL_SERVICE_RESTRICTION, null, null));
      mvc.perform(get(TIMER_PATH).secure(true).cookie(guest.cookie()))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.data.reasonCode").value(ErrorCode.FULL_SERVICE_RESTRICTED.name()));

      doReturn(RELEASED_AT).when(sanctionTestClock).instant();
      releaseSanction(admin, csrf, guest.guestId(), full.sanctionId());
      var paused = readTimer(guest);
      long remainingMs = Duration.between(suspendedAt, endsAt).toMillis();
      assertThat(paused.path("status").asString()).isEqualTo("PAUSED");
      assertThat(paused.path("intervalId").asString()).isEqualTo(intervalId);
      assertThat(paused.path("remainingMs").asLong()).isEqualTo(remainingMs);
      mvc.perform(get("/api/v1/todos").secure(true).cookie(guest.cookie()))
          .andExpect(status().isOk());

      StompSession tab = openGuestTab(stomp, guest);
      try {
        BlockingQueue<JsonNode> assignments = subscribe(tab, "/user/queue/room-assigned");
        tab.send("/app/rooms/join", new byte[0]);
        JsonNode denied = assignments.poll(5, SECONDS);
        assertThat(denied).isNotNull();
        assertThat(denied.path("code").asInt()).isEqualTo(403);
        assertThat(denied.path("message").asString()).isEqualTo(ErrorCode.SHARED_ROOM_RESTRICTED.getMessage());
        assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();

        mvc.perform(post(TIMER_PATH + "/actions").secure(true).cookie(guest.cookie())
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"action":"RESUME","intervalId":"%s"}
                    """.formatted(intervalId)))
            .andExpect(status().isOk());
        var resumed = readTimer(guest);
        assertThat(resumed.path("status").asString()).isEqualTo("RUNNING");
        assertThat(resumed.path("intervalId").asString()).isEqualTo(intervalId);
        assertThat(Instant.parse(resumed.path("endsAt").asString())).isEqualTo(RELEASED_AT.plusMillis(remainingMs));
      } finally {
        if (tab.isConnected()) {
          tab.disconnect();
        }
      }
    } finally {
      stomp.stop();
      mvc.perform(delete("/api/v1/guests/me").secure(true).cookie(guest.cookie()));
    }
  }

  @ParameterizedTest(name = "{0} 제재 감사 이력 조회 권한")
  @ValueSource(strings = {"GET", "HEAD"})
  @DisplayName("제재 감사 이력 GET·HEAD를 관리자에게만 허용한다")
  void restrictsSanctionHistoryToAdministrators(String method) throws Exception {
    var admin = login(ADMIN_LOGIN_ID);
    String loginId = "sanction-history-" + method.toLowerCase(Locale.ROOT);
    registerManager(loginId);
    var manager = login(loginId);
    HttpMethod httpMethod = HttpMethod.valueOf(method);

    mvc.perform(request(httpMethod, HISTORY_PATH).secure(true)).andExpect(status().isUnauthorized());
    mvc.perform(request(httpMethod, HISTORY_PATH).secure(true).session(manager)).andExpect(status().isForbidden());
    mvc.perform(request(httpMethod, HISTORY_PATH).secure(true).session(admin)).andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
  }

  @Test
  @DisplayName("제재 적용·해제 이력을 게스트와 신고로 필터링하고 최신순으로 페이지 처리한다")
  void listsApplyAndReleaseHistoryWithFiltersAndPagination() throws Exception {
    long guestId = signUp("이력 대상");
    long otherGuestId = signUp("다른 이력 대상");
    long managerId = registerManager("sanction-history-creator");
    long reportId = insertReviewingReport(guestId, managerId);
    var manager = login("sanction-history-creator");
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);

    var linked = createSanction(manager, readCsrf(manager), guestId,
        sanctionBody(GuestSanctionType.SHARED_ROOM_RESTRICTION, EXPIRES_AT, reportId));
    var unlinked = createSanction(admin, csrf, guestId, sanctionBody(GuestSanctionType.WARNING, null, null));
    var other = createSanction(admin, csrf, otherGuestId, sanctionBody(GuestSanctionType.WARNING, null, null));
    doReturn(RELEASED_AT).when(sanctionTestClock).instant();
    releaseSanction(admin, csrf, guestId, linked.sanctionId());

    // 해제가 가장 최근이고, 같은 시각의 적용 이력은 감사 ID 내림차순으로 페이지를 나눈다.
    var firstPage = readHistory(admin, Map.of("page", "0", "size", "2"));
    var secondPage = readHistory(admin, Map.of("page", "1", "size", "2"));
    assertThat(firstPage).extracting(AdminGuestSanctionHistoryResponse::page, AdminGuestSanctionHistoryResponse::size,
        AdminGuestSanctionHistoryResponse::totalElements, AdminGuestSanctionHistoryResponse::totalPages)
        .containsExactly(0, 2, 4L, 2);
    assertThat(secondPage).extracting(AdminGuestSanctionHistoryResponse::page, AdminGuestSanctionHistoryResponse::size,
        AdminGuestSanctionHistoryResponse::totalElements, AdminGuestSanctionHistoryResponse::totalPages)
        .containsExactly(1, 2, 4L, 2);
    assertThat(firstPage.audits()).extracting(AuditItem::sanctionId)
        .containsExactly(linked.sanctionId(), other.sanctionId());
    assertThat(secondPage.audits()).extracting(AuditItem::sanctionId)
        .containsExactly(unlinked.sanctionId(), linked.sanctionId());

    var guestHistory = readHistory(admin, Map.of("guestId", Long.toString(guestId)));
    assertThat(guestHistory.totalElements()).isEqualTo(3);
    assertThat(guestHistory.audits()).extracting(AuditItem::sanctionId)
        .containsExactly(linked.sanctionId(), unlinked.sanctionId(), linked.sanctionId());

    var reportFilter = Map.of("reportId", Long.toString(reportId));
    var reportHistory = readHistory(admin, reportFilter);
    assertThat(reportHistory.totalElements()).isEqualTo(2);
    assertThat(reportHistory.audits()).hasSize(2).allSatisfy(audit -> {
      assertThat(audit.sanctionId()).isEqualTo(linked.sanctionId());
      assertThat(audit.guestId()).isEqualTo(guestId);
      assertThat(audit.reportId()).isEqualTo(reportId);
      assertThat(audit.type()).isEqualTo(GuestSanctionType.SHARED_ROOM_RESTRICTION);
      assertThat(audit.appliedAt()).isEqualTo(APPLIED_AT);
      assertThat(audit.expiresAt()).isEqualTo(EXPIRES_AT);
    });
    var released = reportHistory.audits().getFirst();
    assertThat(released).extracting(AuditItem::action, AuditItem::actorOperatorId, AuditItem::actorRole,
        AuditItem::reason, AuditItem::createdAt)
        .containsExactly(Action.RELEASE, adminOperatorId(), OperatorRole.ADMIN, RELEASE_REASON, RELEASED_AT);
    var applied = reportHistory.audits().getLast();
    assertThat(applied).extracting(AuditItem::action, AuditItem::actorOperatorId, AuditItem::actorRole,
        AuditItem::reason, AuditItem::createdAt)
        .containsExactly(Action.APPLY, managerId, OperatorRole.MANAGER, REASON, APPLIED_AT);
    assertThat(readHistory(admin, Map.of("guestId", Long.toString(guestId), "reportId", Long.toString(reportId))))
        .isEqualTo(reportHistory);
    var mismatched = readHistory(admin, Map.of("guestId", Long.toString(otherGuestId), "reportId", Long.toString(reportId)));
    assertThat(mismatched.audits()).isEmpty();
    assertThat(mismatched.totalElements()).isZero();
  }

  @Test
  @DisplayName("V30 감사 만료 직전에는 이력이 보이고 정확히 만료 시각부터 조회에서 빠진다")
  void excludesExpiredAuditRowsBeforeTheCleanupRuns() throws Exception {
    assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '30'", Boolean.class))
        .isTrue();
    long guestId = signUp("보관 기한 대상");
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    var sanction = createSanction(admin, csrf, guestId,
        sanctionBody(GuestSanctionType.SHARED_ROOM_RESTRICTION, EXPIRES_AT, null));
    doReturn(RELEASED_AT).when(sanctionTestClock).instant();
    releaseSanction(admin, csrf, guestId, sanction.sanctionId());
    Instant applyAuditExpiresAt = APPLIED_AT.atOffset(ZoneOffset.UTC).plusYears(1).toInstant();
    Instant releaseAuditExpiresAt = RELEASED_AT.atOffset(ZoneOffset.UTC).plusYears(1).toInstant();

    // 제재 만료와 감사 만료는 독립적이다. 적용·해제 감사의 만료도 각각 판단한다.
    doReturn(applyAuditExpiresAt.minusNanos(1)).when(sanctionTestClock).instant();
    assertThat(readHistory(admin, Map.of()).audits()).extracting(AuditItem::action)
        .containsExactly(Action.RELEASE, Action.APPLY);
    doReturn(applyAuditExpiresAt).when(sanctionTestClock).instant();
    var remaining = readHistory(admin, Map.of());
    assertThat(remaining.audits()).extracting(AuditItem::action).containsExactly(Action.RELEASE);
    assertThat(remaining.totalElements()).isEqualTo(1);
    doReturn(releaseAuditExpiresAt).when(sanctionTestClock).instant();
    var expired = readHistory(admin, Map.of());
    assertThat(expired.audits()).isEmpty();
    assertThat(expired.totalElements()).isZero();
    assertThat(readAudits(sanction.sanctionId())).hasSize(2);
  }

  @Test
  @DisplayName("게스트와 신고가 삭제돼도 감사 이력은 남고 삭제된 참조는 null로 반환한다")
  void returnsNullReferencesAfterGuestAndReportDeletion() throws Exception {
    var guest = signUpGuest("삭제된 이력 대상");
    var admin = login(ADMIN_LOGIN_ID);
    long reportId = insertReviewingReport(guest.guestId(), adminOperatorId());
    var sanction = createSanction(admin, readCsrf(admin), guest.guestId(),
        sanctionBody(GuestSanctionType.WARNING, null, reportId));

    mvc.perform(delete("/api/v1/guests/me").secure(true).cookie(guest.cookie())).andExpect(status().isNoContent());

    var reportFilter = Map.of("reportId", Long.toString(reportId));
    historyRequest(admin, reportFilter).andExpect(jsonPath("$.data.audits[0].guestId").value(nullValue()))
        .andExpect(jsonPath("$.data.audits[0].reportId").value(reportId));
    assertThat(readHistory(admin, Map.of("guestId", Long.toString(guest.guestId()))).totalElements()).isZero();

    transaction().executeWithoutResult(ignored -> assertThat(jdbc.update("DELETE FROM report WHERE id = ?", reportId))
        .isEqualTo(1));

    historyRequest(admin, Map.of())
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.audits[0].sanctionId").value(sanction.sanctionId()))
        .andExpect(jsonPath("$.data.audits[0].guestId").value(nullValue()))
        .andExpect(jsonPath("$.data.audits[0].reportId").value(nullValue()));
    assertThat(readHistory(admin, reportFilter).totalElements()).isZero();
  }

  private ResultActions historyRequest(MockHttpSession admin, Map<String, String> query) throws Exception {
    var request = get(HISTORY_PATH).secure(true).session(admin);
    query.forEach((name, value) -> request.param(name, value));
    return mvc.perform(request).andExpect(status().isOk());
  }

  private AdminGuestSanctionHistoryResponse readHistory(MockHttpSession admin, Map<String, String> query) throws Exception {
    var response = historyRequest(admin, query).andReturn().getResponse();
    return objectMapper.treeToValue(objectMapper.readTree(response.getContentAsByteArray()).path("data"),
        AdminGuestSanctionHistoryResponse.class);
  }

  private long signUp(String nickname) {
    return signUpGuest(nickname).guestId();
  }

  private GuestSession signUpGuest(String nickname) {
    String token = guestService.guestSignUp(new GuestSignUpRequest(nickname, null, null));
    return new GuestSession(authService.validateHttpSession(token), new Cookie("guestId", token));
  }

  private long registerManager(String loginId) {
    var manager = OperatorAccount.createManager(signUp("제재 매니저"));
    manager.registerManagerCredentials(loginId, passwordEncoder.encode(OPERATOR_PASSWORD));
    return operatorAccounts.saveAndFlush(manager).getOperatorId();
  }

  private long adminOperatorId() {
    return operatorAccounts.findByLoginId(ADMIN_LOGIN_ID).orElseThrow().getOperatorId();
  }

  private long insertReviewingReport(long guestId, long operatorId) {
    long reporterId = signUp("신고자");
    return transaction().execute(ignored -> jdbc.queryForObject("""
        INSERT INTO report (reporter_guest_id, target_guest_id, type, status, occurred_at,
            target_nickname, assignee_operator_id, assigned_at)
        VALUES (?, ?, 'BUG_ABUSE', 'UNDER_REVIEW', ?, ?, ?, ?)
        RETURNING id
        """, Long.class, reporterId, guestId, APPLIED_AT.minusSeconds(120).atOffset(ZoneOffset.UTC),
        "제재 대상", operatorId, APPLIED_AT.minusSeconds(60).atOffset(ZoneOffset.UTC)));
  }

  private MockHttpSession login(String loginId) throws Exception {
    var session = new MockHttpSession();
    var csrf = readCsrf(session);
    var result = mvc.perform(post(AUTH_PATH + "/login").secure(true).session(session)
            .header(csrf.name(), csrf.token()).contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("loginId", loginId, "password", OPERATOR_PASSWORD))))
        .andExpect(status().isNoContent()).andReturn();
    return (MockHttpSession) result.getRequest().getSession(false);
  }

  private CsrfHeader readCsrf(MockHttpSession session) throws Exception {
    var response = mvc.perform(get(AUTH_PATH + "/csrf").secure(true).session(session))
        .andExpect(status().isOk()).andReturn().getResponse();
    var data = objectMapper.readTree(response.getContentAsByteArray()).path("data");
    return new CsrfHeader(data.path("headerName").asString(), data.path("token").asString());
  }

  private Map<String, Object> sanctionBody(GuestSanctionType type, Instant expiresAt, Long reportId) {
    Map<String, Object> body = new HashMap<>();
    body.put("type", type.name());
    body.put("reason", " " + REASON + " ");
    if (expiresAt != null) {
      body.put("expiresAt", expiresAt.toString());
    }
    if (reportId != null) {
      body.put("reportId", reportId);
    }
    return body;
  }

  private MockHttpServletRequestBuilder sanctionRequest(MockHttpSession session, long guestId, Map<String, Object> body) {
    return post(PATH, guestId).secure(true).session(session).contentType(MediaType.APPLICATION_JSON)
        .content(objectMapper.writeValueAsString(body));
  }

  private MockHttpServletRequestBuilder sanctionRequest(MockHttpSession session, CsrfHeader csrf, long guestId,
      Map<String, Object> body) {
    return sanctionRequest(session, guestId, body).header(csrf.name(), csrf.token());
  }

  private AdminGuestSanctionResponse createSanction(MockHttpSession session, CsrfHeader csrf, long guestId,
      Map<String, Object> body) throws Exception {
    var response = mvc.perform(sanctionRequest(session, csrf, guestId, body))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.code").value(201))
        .andExpect(jsonPath("$.data.sanctionId").isNumber())
        .andReturn().getResponse();
    var data = objectMapper.readTree(response.getContentAsByteArray()).path("data");
    return objectMapper.treeToValue(data, AdminGuestSanctionResponse.class);
  }

  private AdminGuestSanctionResponse readSanction(long sanctionId) {
    return jdbc.queryForObject("""
        SELECT id, guest_id, report_id, type, applied_at, expires_at, target_participation_id
        FROM guest_sanction WHERE id = ?
        """, (row, index) -> {
      var expiresAt = row.getObject("expires_at", OffsetDateTime.class);
      return new AdminGuestSanctionResponse(row.getLong("id"), row.getLong("guest_id"),
          row.getObject("report_id", Long.class), GuestSanctionType.valueOf(row.getString("type")),
          row.getObject("applied_at", OffsetDateTime.class).toInstant(),
          expiresAt == null ? null : expiresAt.toInstant(), row.getObject("target_participation_id", UUID.class));
    }, sanctionId);
  }

  private AdminGuestSanctionReleaseResponse releaseSanction(MockHttpSession session, CsrfHeader csrf, long guestId,
      long sanctionId) throws Exception {
    var response = mvc.perform(releaseRequest(session, csrf, guestId, sanctionId,
            Map.of("reason", " " + RELEASE_REASON + " ")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.code").value(200))
        .andReturn().getResponse();
    return objectMapper.treeToValue(objectMapper.readTree(response.getContentAsByteArray()).path("data"),
        AdminGuestSanctionReleaseResponse.class);
  }

  private void releaseWithExpirationWaiting(GuestSession guest, MockHttpSession admin, CsrfHeader csrf,
      long sanctionId, Instant committedAt, ResultMatcher timerStatusBeforeCommit) throws Exception {
    var releaseWritten = new CompletableFuture<Integer>();
    var allowCommit = new CountDownLatch(1);
    doReturn(RELEASED_AT).when(sanctionTestClock).instant();
    try (var executor = Executors.newFixedThreadPool(2)) {
      var release = executor.submit(() -> transaction().executeWithoutResult(ignored -> {
        assertThatCode(() -> releaseSanction(admin, csrf, guest.guestId(), sanctionId)).doesNotThrowAnyException();
        // 서비스 호출은 끝났지만 바깥 트랜잭션의 게스트 행 잠금은 유지된다.
        releaseWritten.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
        assertThatCode(() -> assertThat(allowCommit.await(15, SECONDS)).isTrue()).doesNotThrowAnyException();
      }));
      try {
        int releaseBackend = releaseWritten.get(8, SECONDS);
        doReturn(committedAt).when(sanctionTestClock).instant();
        var expiration = executor.submit(expirationScheduler::notifyExpiredRestrictions);
        // 만료 배치가 수동 해제 트랜잭션의 게스트 행 잠금을 기다리는지 확인한다.
        await().atMost(Duration.ofSeconds(8)).until(() -> Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM pg_locks WHERE NOT granted AND ? = ANY(pg_blocking_pids(pid)))
            """, Boolean.class, releaseBackend)));
        mvc.perform(get(TIMER_PATH).secure(true).cookie(guest.cookie())).andExpect(timerStatusBeforeCommit);
        notifications.assertNoNotification(SANCTION_RELEASED, guest.guestId());

        allowCommit.countDown();
        release.get(8, SECONDS);
        expiration.get(8, SECONDS);
      } finally {
        allowCommit.countDown();
      }
    }
  }

  private MockHttpServletRequestBuilder releaseRequest(MockHttpSession session, long guestId, long sanctionId,
      Map<String, ?> body) {
    return post(RELEASE_PATH, guestId, sanctionId).secure(true).session(session)
        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
  }

  private MockHttpServletRequestBuilder releaseRequest(MockHttpSession session, CsrfHeader csrf, long guestId,
      long sanctionId, Map<String, ?> body) {
    return releaseRequest(session, guestId, sanctionId, body).header(csrf.name(), csrf.token());
  }

  private void assertReleaseNotification(long guestId, long sanctionId, GuestAccessScope scope, Instant notifiedAt) {
    notifications.assertOnlyRecipient(SANCTION_RELEASED, sanctionId, guestId);
    assertThat(jdbc.queryForObject("SELECT access_scope_after_release FROM guest_sanction WHERE id = ?",
        String.class, sanctionId)).isEqualTo(scope.name());
    assertThat(jdbc.queryForObject("""
        SELECT created_at FROM guest_notification WHERE guest_id = ? AND type = 'SANCTION_RELEASED' AND source_id = ?
        """, OffsetDateTime.class, guestId, sanctionId).toInstant()).isEqualTo(notifiedAt);
  }

  private List<Long> releaseNotificationSources(long guestId) {
    return jdbc.queryForList("""
        SELECT source_id FROM guest_notification WHERE guest_id = ? AND type = 'SANCTION_RELEASED' ORDER BY id
        """, Long.class, guestId);
  }

  private Instant readReleasedAt(long sanctionId) {
    var value = jdbc.queryForObject("SELECT released_at FROM guest_sanction WHERE id = ?", OffsetDateTime.class,
        sanctionId);
    return value == null ? null : value.toInstant();
  }

  private void assertApplyAudit(long sanctionId, long operatorId, OperatorRole role) {
    assertThat(readAudits(sanctionId)).containsExactly(new StoredAudit(operatorId, role, "APPLY", REASON, APPLIED_AT));
  }

  private void assertReleasedSanction(long sanctionId, Instant releasedAt) {
    long administratorId = adminOperatorId();
    assertThat(readReleasedAt(sanctionId)).isEqualTo(releasedAt);
    assertThat(readAudits(sanctionId)).containsExactly(
        new StoredAudit(administratorId, OperatorRole.ADMIN, "APPLY", REASON, APPLIED_AT),
        new StoredAudit(administratorId, OperatorRole.ADMIN, "RELEASE", RELEASE_REASON, releasedAt));
  }

  private List<StoredAudit> readAudits(long sanctionId) {
    return jdbc.query("""
        SELECT actor_operator_id, actor_role, action, reason, created_at
        FROM guest_sanction_audit WHERE sanction_id = ?
        ORDER BY id
        """, (row, index) -> new StoredAudit(row.getLong("actor_operator_id"),
        OperatorRole.valueOf(row.getString("actor_role")), row.getString("action"), row.getString("reason"),
        row.getObject("created_at", OffsetDateTime.class).toInstant()), sanctionId);
  }

  private JsonNode readTimer(GuestSession guest) throws Exception {
    var response = mvc.perform(get(TIMER_PATH).secure(true).cookie(guest.cookie()))
        .andExpect(status().isOk()).andReturn().getResponse();
    return objectMapper.readTree(response.getContentAsByteArray()).path("data");
  }

  private StompSession openGuestTab(WebSocketStompClient stomp, GuestSession guest) throws Exception {
    var headers = new WebSocketHttpHeaders();
    headers.add("Cookie", guest.cookie().getName() + "=" + guest.cookie().getValue());
    return stomp.connectAsync("ws://127.0.0.1:" + port + "/ws-stomp", headers, new StompHeaders(),
        new StompSessionHandlerAdapter() {}).get(5, SECONDS);
  }

  private BlockingQueue<JsonNode> subscribe(StompSession tab, String destination) {
    BlockingQueue<JsonNode> frames = new LinkedBlockingQueue<>();
    tab.subscribe(destination, new StompFrameHandler() {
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

  private void assertNoSanctionsOrAudits() {
    assertThat(jdbc.queryForObject("SELECT count(*) FROM guest_sanction", Long.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM guest_sanction_audit", Long.class)).isZero();
  }

  private TransactionTemplate transaction() {
    return new TransactionTemplate(transactionManager);
  }

  private static String jdbcUrl() {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class SanctionClockConfiguration {

    @Bean
    @Primary
    Clock sanctionTestClock() {
      return Clock.fixed(APPLIED_AT, ZoneOffset.UTC);
    }
  }

  private record CsrfHeader(String name, String token) {
  }

  private record GuestSession(long guestId, Cookie cookie) {
  }

  private record StoredAudit(long actorOperatorId, OperatorRole role, String action, String reason, Instant createdAt) {
  }
}
