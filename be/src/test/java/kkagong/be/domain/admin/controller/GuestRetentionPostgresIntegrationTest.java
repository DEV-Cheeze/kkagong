package kkagong.be.domain.admin.controller;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import kkagong.be.domain.admin.entity.GuestRetentionAudit;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.GuestRetentionAuditRepository;
import kkagong.be.domain.admin.service.GuestRetentionService;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.guest.service.GuestDeletionService;
import kkagong.be.domain.guest.service.GuestExpirationScheduler;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(properties = {
    "spring.jpa.show-sql=false",
    "kkagong.admin.bootstrap.login-id=",
    "kkagong.admin.bootstrap.password=",
    "kkagong.guest.expiration-cleanup-cron=-"
})
@AutoConfigureTestDatabase(replace = Replace.NONE)
@AutoConfigureMockMvc
@ActiveProfiles("postgresql")
class GuestRetentionPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER =
      System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD =
      System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final String SCHEMA =
      "guest_retention_" + UUID.randomUUID().toString().replace("-", "");
  private static final String COOKIE_NAME = "guestId";
  private static final String REASON = "보관 기한 연장 요청";
  private static final long ADMIN_OPERATOR_ID = 1L;

  @Autowired
  private MockMvc mvc;

  @Autowired
  private GuestRetentionService retentionService;

  @Autowired
  private GuestRetentionAuditRepository retentionAudits;

  @Autowired
  private GuestExpirationScheduler expirationScheduler;

  @Autowired
  private GuestDeletionService deletionService;

  @Autowired
  private GuestRepository guests;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> jdbcUrl(SCHEMA));
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
  }

  @AfterAll
  static void dropTestSchema() {
    dropSchema(SCHEMA);
  }

  @Test
  @DisplayName("V14의 게스트와 설정을 유지하며 V15 감사 테이블을 적용한다")
  void upgradesFromV14AndPreservesGuestData() {
    String upgradeSchema = SCHEMA + "_v14";
    var dataSource = new DriverManagerDataSource(jdbcUrl(upgradeSchema), POSTGRES_USER, POSTGRES_PASSWORD);
    var upgradeJdbc = new JdbcTemplate(dataSource);
    var migration = Flyway.configure().dataSource(dataSource).schemas(upgradeSchema);
    LocalDateTime expiresAt = LocalDateTime.now().plusDays(12).withNano(0);

    try {
      migration.target("14").load().migrate();
      long guestId = insertGuestWithSettings(upgradeJdbc, expiresAt);
      upgradeJdbc.update("UPDATE guest_setting SET focus_minutes = 45 WHERE guest_id = ?", guestId);

      migration.target("15").load().migrate();

      assertThat(upgradeJdbc.queryForObject("""
          SELECT success FROM flyway_schema_history WHERE version = '15'
          """, Boolean.class)).isTrue();
      assertThat(upgradeJdbc.queryForObject("""
          SELECT expires_at FROM guest WHERE guest_id = ?
          """, OffsetDateTime.class, guestId).toInstant()).isEqualTo(toInstant(expiresAt));
      assertThat(upgradeJdbc.queryForObject("""
          SELECT focus_minutes FROM guest_setting WHERE guest_id = ?
          """, Integer.class, guestId)).isEqualTo(45);
      assertThat(upgradeJdbc.queryForObject("SELECT count(*) FROM guest_retention_audit", Long.class))
          .isZero();
    } finally {
      dropSchema(upgradeSchema);
    }
  }

  @ParameterizedTest(name = "관리자 연장 = {0}")
  @ValueSource(booleans = {false, true})
  @DisplayName("재방문 후 PostgreSQL에 저장된 기한과 기존 토큰 쿠키의 수명이 일치한다")
  void renewsVisitAndCookieUsingFinalPostgresExpiration(boolean extended) throws Exception {
    String nickname = extended ? "연장후재방문" : "일반재방문";
    Cookie original = mvc.perform(post("/api/v1/guests/signup").secure(true)
            .contentType(MediaType.APPLICATION_JSON).content("""
                {"nickname":"%s"}
                """.formatted(nickname)))
        .andExpect(status().isNoContent())
        .andExpect(cookie().exists(COOKIE_NAME))
        .andReturn().getResponse().getCookie(COOKIE_NAME);
    long guestId = jdbc.queryForObject("SELECT guest_id FROM guest WHERE nickname = ?",
        Long.class, nickname);
    LocalDateTime previousVisit = LocalDateTime.now().minusDays(10).withNano(0);
    LocalDateTime previousExpiry = previousVisit.plusDays(30);
    new TransactionTemplate(transactionManager).executeWithoutResult(ignored ->
        jdbc.update("UPDATE guest SET last_seen_at = ?, expires_at = ? WHERE guest_id = ?",
            previousVisit.atZone(ZoneId.systemDefault()).toOffsetDateTime(),
            previousExpiry.atZone(ZoneId.systemDefault()).toOffsetDateTime(), guestId));

    LocalDateTime extendedExpiry = previousVisit.plusDays(60);
    if (extended) {
      retentionService.extendRetention(ADMIN_OPERATOR_ID, OperatorRole.ADMIN, guestId,
          extendedExpiry, REASON);
    }

    Instant requestStartedAt = Instant.now();
    Cookie renewed = mvc.perform(post("/api/v1/guests/me").secure(true).cookie(original))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.guestProfile.nickname").value(nickname))
        .andExpect(cookie().value(COOKIE_NAME, original.getValue()))
        .andReturn().getResponse().getCookie(COOKIE_NAME);
    Instant requestCompletedAt = Instant.now();

    var guest = guests.findById(guestId).orElseThrow();
    assertThat(guest.getLastSeenAt()).isAfter(previousVisit);
    LocalDateTime expectedExpiry = extended ? extendedExpiry : guest.getLastSeenAt().plusDays(30);
    assertThat(guest.getExpiresAt()).isEqualTo(expectedExpiry);
    Instant expiresAt = toInstant(guest.getExpiresAt());
    assertThat((long) renewed.getMaxAge())
        .isBetween(Duration.between(requestCompletedAt, expiresAt).getSeconds(),
            Duration.between(requestStartedAt, expiresAt).getSeconds());

    if (extended) {
      assertThat(auditsFor(guestId)).singleElement().satisfies(audit -> {
        assertThat(audit.getActorOperatorId()).isEqualTo(ADMIN_OPERATOR_ID);
        assertThat(audit.getActorRole()).isEqualTo(OperatorRole.ADMIN);
        assertThat(audit.getPreviousExpiresAt()).isEqualTo(previousExpiry);
        assertThat(audit.getNewExpiresAt()).isEqualTo(extendedExpiry);
        assertThat(audit.getReason()).isEqualTo(REASON);
      });
    }
  }

  @Test
  @DisplayName("연장이 먼저 행을 잠그면 커밋 후 만료 배치가 갱신된 기한을 다시 확인한다")
  void expirationBatchSkipsGuestAfterExtensionCommits() throws Exception {
    long guestId = createGuestWithSettings(LocalDateTime.now().minusMinutes(1).withNano(0));
    LocalDateTime extendedExpiry = LocalDateTime.now().plusDays(45).withNano(0);
    var transaction = new TransactionTemplate(transactionManager);

    try (var executor = Executors.newSingleThreadExecutor()) {
      var deletion = transaction.execute(ignored -> {
        int backendPid = backendPid();
        retentionService.extendRetention(ADMIN_OPERATOR_ID, OperatorRole.ADMIN, guestId,
            extendedExpiry, REASON);

        // 삭제 배치가 이전 값으로 대상을 찾고 실제 행 잠금을 기다릴 때까지 커밋을 보류한다.
        var pending = executor.submit(expirationScheduler::deleteExpiredGuests);
        awaitRowLockWait(backendPid);
        return pending;
      });
      deletion.get(8, SECONDS);
    }

    assertThat(guests.findExpiresAtByGuestId(guestId)).contains(extendedExpiry);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM guest_setting WHERE guest_id = ?",
        Long.class, guestId)).isEqualTo(1L);
    assertThat(auditsFor(guestId)).hasSize(1);
  }

  @Test
  @DisplayName("삭제가 먼저 커밋되면 잠금을 기다리던 연장은 404로 실패한다")
  void extensionDoesNotRestoreGuestDeletedDuringLockWait() throws Exception {
    long guestId = createGuestWithSettings(LocalDateTime.now().minusMinutes(1).withNano(0));
    LocalDateTime extendedExpiry = LocalDateTime.now().plusDays(45).withNano(0);
    var transaction = new TransactionTemplate(transactionManager);

    try (var executor = Executors.newSingleThreadExecutor()) {
      var extension = transaction.execute(ignored -> {
        int backendPid = backendPid();
        assertThat(deletionService.deleteExpiredGuest(guestId)).isTrue();

        var pending = executor.submit(() -> retentionService.extendRetention(ADMIN_OPERATOR_ID,
            OperatorRole.ADMIN, guestId, extendedExpiry, REASON));
        awaitRowLockWait(backendPid);
        return pending;
      });

      assertThatThrownBy(() -> extension.get(8, SECONDS)).cause()
          .isInstanceOfSatisfying(ErrorException.class,
              error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.ADMIN_TARGET_GUEST_NOT_FOUND));
    }

    assertThat(guests.existsById(guestId)).isFalse();
    assertThat(auditsFor(guestId)).isEmpty();
  }

  @Test
  @DisplayName("PostgreSQL에서 감사 이력 저장이 실패하면 보관 기한 연장이 롤백된다")
  void rollsBackExtensionWhenPostgresRejectsAudit() {
    LocalDateTime previousExpiry = LocalDateTime.now().plusDays(10).withNano(0);
    long guestId = createGuestWithSettings(previousExpiry);
    var transaction = new TransactionTemplate(transactionManager);
    transaction.executeWithoutResult(ignored -> jdbc.execute("""
        ALTER TABLE guest_retention_audit ADD CONSTRAINT reject_retention_test_audit
        CHECK (guest_id <> %d)
        """.formatted(guestId)));

    try {
      assertThatThrownBy(() -> retentionService.extendRetention(ADMIN_OPERATOR_ID,
          OperatorRole.ADMIN, guestId, previousExpiry.plusDays(30), REASON))
          .isInstanceOf(DataIntegrityViolationException.class);

      assertThat(guests.findExpiresAtByGuestId(guestId)).contains(previousExpiry);
      assertThat(auditsFor(guestId)).isEmpty();
    } finally {
      transaction.executeWithoutResult(ignored -> jdbc.execute(
          "ALTER TABLE guest_retention_audit DROP CONSTRAINT reject_retention_test_audit"));
    }
  }

  private List<GuestRetentionAudit> auditsFor(long guestId) {
    return retentionAudits.findAll().stream()
        .filter(audit -> audit.getGuestId().equals(guestId))
        .toList();
  }

  private long createGuestWithSettings(LocalDateTime expiresAt) {
    // 자동 커밋을 끈 애플리케이션 데이터소스에서 게스트와 설정을 테스트 전에 함께 커밋한다.
    return new TransactionTemplate(transactionManager)
        .execute(ignored -> insertGuestWithSettings(jdbc, expiresAt));
  }

  private static long insertGuestWithSettings(JdbcTemplate database, LocalDateTime expiresAt) {
    OffsetDateTime expiry = expiresAt.atZone(ZoneId.systemDefault()).toOffsetDateTime();
    long guestId = database.queryForObject("""
        INSERT INTO guest (auth_token_hash, nickname, character_type, drink_type, last_seen_at, expires_at)
        VALUES (?, '연장 테스트', 'Default_Male', 'Americano_ICE', ?, ?) RETURNING guest_id
        """, Long.class, UUID.randomUUID().toString(), expiry.minusDays(30), expiry);
    database.update("INSERT INTO guest_setting (guest_id) VALUES (?)", guestId);
    return guestId;
  }

  private int backendPid() {
    return jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
  }

  private void awaitRowLockWait(int blockingBackend) {
    await().alias("게스트 행 잠금 대기").atMost(Duration.ofSeconds(8)).until(() ->
        Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (
              SELECT 1 FROM pg_locks WHERE NOT granted AND ? = ANY(pg_blocking_pids(pid))
            )
            """, Boolean.class, blockingBackend)));
  }

  private static Instant toInstant(LocalDateTime time) {
    return time.atZone(ZoneId.systemDefault()).toInstant();
  }

  private static String jdbcUrl(String schema) {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + schema;
  }

  private static void dropSchema(String schema) {
    var cleanup = new JdbcTemplate(new DriverManagerDataSource(POSTGRES_URL, POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
  }
}
