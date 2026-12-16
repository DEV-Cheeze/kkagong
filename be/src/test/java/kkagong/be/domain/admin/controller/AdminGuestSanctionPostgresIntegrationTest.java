package kkagong.be.domain.admin.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import kkagong.be.domain.admin.dto.response.AdminGuestSanctionResponse;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.service.AuthService;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.domain.sanction.enums.GuestSanctionType;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.room.RoomParticipant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(properties = {
    "spring.jpa.show-sql=false",
    "kkagong.guest.expiration-cleanup-cron=-",
    "kkagong.guest.access-ip-cleanup-cron=-"
})
@AutoConfigureMockMvc
@ActiveProfiles("postgresql")
@Import(AdminGuestSanctionPostgresIntegrationTest.SanctionClockConfiguration.class)
class AdminGuestSanctionPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final String SCHEMA = "admin_sanction_test_" + UUID.randomUUID().toString().replace("-", "");
  private static final String PATH = "/api/v1/admin/guests/{guestId}/sanctions";
  private static final String AUTH_PATH = "/api/v1/admin/auth";
  private static final String ADMIN_LOGIN_ID = "sanction-initial-admin";
  private static final String OPERATOR_PASSWORD = "sanction-test-password";
  private static final String REASON = "공동 카페 이용 방해 확인";
  private static final Instant APPLIED_AT = Instant.now().truncatedTo(ChronoUnit.SECONDS).plusNanos(123_456_000);
  private static final Instant EXPIRES_AT = APPLIED_AT.plusSeconds(3600);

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
    } finally {
      transaction().executeWithoutResult(ignored -> {
        jdbc.execute("ALTER TABLE guest_sanction_audit DROP CONSTRAINT reject_test_guest_sanction_audit");
        jdbc.execute("DROP TABLE sanction_audit_test_allowed");
      });
    }
  }

  private long signUp(String nickname) {
    String token = guestService.guestSignUp(new GuestSignUpRequest(nickname, null, null));
    return authService.validateToken(token);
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

  private void assertApplyAudit(long sanctionId, long operatorId, OperatorRole role) {
    var audits = jdbc.query("""
        SELECT actor_operator_id, actor_role, action, reason, created_at
        FROM guest_sanction_audit WHERE sanction_id = ?
        """, (row, index) -> new StoredAudit(row.getLong("actor_operator_id"),
        OperatorRole.valueOf(row.getString("actor_role")), row.getString("action"), row.getString("reason"),
        row.getObject("created_at", OffsetDateTime.class).toInstant()), sanctionId);
    assertThat(audits).containsExactly(new StoredAudit(operatorId, role, "APPLY", REASON, APPLIED_AT));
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

  private record StoredAudit(long actorOperatorId, OperatorRole role, String action, String reason, Instant createdAt) {
  }
}
