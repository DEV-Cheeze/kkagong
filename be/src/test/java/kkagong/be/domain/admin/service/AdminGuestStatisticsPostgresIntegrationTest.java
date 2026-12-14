package kkagong.be.domain.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mockStatic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.service.GuestService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@EnabledIfEnvironmentVariable(named = "ADMIN_STATISTICS_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(properties = {
    "spring.jpa.show-sql=false",
    "kkagong.admin.bootstrap.login-id=",
    "kkagong.admin.bootstrap.password="
})
@AutoConfigureTestDatabase(replace = Replace.NONE)
@AutoConfigureMockMvc
@ActiveProfiles("postgresql")
@ExtendWith(OutputCaptureExtension.class)
class AdminGuestStatisticsPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("ADMIN_STATISTICS_POSTGRES_URL");
  private static final String POSTGRES_USER =
      System.getenv().getOrDefault("ADMIN_STATISTICS_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD =
      System.getenv().getOrDefault("ADMIN_STATISTICS_POSTGRES_PASSWORD", "");
  private static final String SCHEMA =
      "guest_statistics_" + UUID.randomUUID().toString().replace("-", "");
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private static final LocalDate REVISIT_DATE = LocalDate.now(SEOUL);
  private static final LocalDate ISSUE_DATE = REVISIT_DATE.minusDays(1);
  private static final Instant SEOUL_MIDNIGHT = REVISIT_DATE.atStartOfDay(SEOUL).toInstant();
  private static final Instant ISSUE_AT = SEOUL_MIDNIGHT.minusSeconds(2);
  private static final Instant REVISIT_AT = SEOUL_MIDNIGHT.plusSeconds(1);

  @Autowired
  private MockMvc mvc;

  @Autowired
  private GuestService guestService;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private DataSource dataSource;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @MockitoSpyBean(name = "clock")
  private Clock clock;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> POSTGRES_URL
        + (POSTGRES_URL.contains("?") ? "&" : "?")
        + "currentSchema=" + SCHEMA + "&ApplicationName=" + SCHEMA);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
  }

  @BeforeEach
  void clearStatisticsAndGuests() {
    doReturn(ISSUE_AT).when(clock).instant();
    new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
      jdbc.update("DELETE FROM guest");
      jdbc.update("DELETE FROM daily_guest_issuance");
      jdbc.update("DELETE FROM daily_guest_revisit");
    });
  }

  @AfterAll
  static void dropTestSchema() {
    var cleanup = new JdbcTemplate(
        new DriverManagerDataSource(POSTGRES_URL, POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  @DisplayName("Flyway V12가 적용되고 커밋된 가입만 서울 발급일에 한 건씩 집계한다")
  void countsOnlyCommittedIssuancesOnTheirSeoulDate() throws Exception {
    assertThat(jdbc.queryForObject("""
        SELECT success FROM flyway_schema_history WHERE version = '12'
        """, Boolean.class)).isTrue();

    signUp("첫가입");
    assertThat(issuedOn(ISSUE_DATE)).isEqualTo(1L);
    signUp("둘째가입");
    assertThat(issuedOn(ISSUE_DATE)).isEqualTo(2L);
    assertThat(issuedOn(REVISIT_DATE)).isZero();

    // 가입 서비스가 이벤트를 발행한 뒤 바깥 트랜잭션을 롤백한다.
    new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
      guestService.guestSignUp(new GuestSignUpRequest("롤백가입", null, null));
      transaction.setRollbackOnly();
    });
    assertThat(jdbc.queryForObject("SELECT count(*) FROM guest", Long.class)).isEqualTo(2L);
    assertThat(issuedOn(ISSUE_DATE)).isEqualTo(2L);
    assertThat(jdbc.queryForObject("SELECT sum(issued_count) FROM daily_guest_issuance", Long.class))
        .isEqualTo(2L);
  }

  @Test
  @DisplayName("자정 전에 시작한 가입이 서울 자정에 커밋되면 새 날짜에 한 번 집계한다")
  void countsSignupOnTheSeoulDateOfCommit() {
    LocalDateTime startedAt = LocalDateTime.ofInstant(ISSUE_AT, ZoneId.systemDefault());
    try (var time = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
      time.when(LocalDateTime::now).thenReturn(startedAt);
      new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
        guestService.guestSignUp(new GuestSignUpRequest("자정경계가입", null, null));
        assertThat(issuedOn(ISSUE_DATE)).isZero();
        assertThat(issuedOn(REVISIT_DATE)).isZero();

        // 가입 요청 시각은 자정 전으로 두고 바깥 트랜잭션의 커밋 시각만 옮긴다.
        doReturn(SEOUL_MIDNIGHT).when(clock).instant();
      });
    }

    assertThat(issuedOn(ISSUE_DATE)).isZero();
    assertThat(issuedOn(REVISIT_DATE)).isEqualTo(1L);
  }

  @Test
  @DisplayName("서울 자정 뒤 같은 쿠키의 두 재방문이 게스트 행 잠금에 경합해도 한 건만 집계한다")
  void countsConcurrentRevisitsOnceAfterSeoulMidnight() throws Exception {
    Cookie guestCookie = signUp("동시재방문");
    long guestId = guestIdOf("동시재방문");
    revisitAt(guestCookie, SEOUL_MIDNIGHT.minusSeconds(1));
    assertThat(revisitsOn(ISSUE_DATE)).isZero();

    try (var requests = Executors.newFixedThreadPool(2);
         var lockConnection = dataSource.getConnection()) {
      lockConnection.setAutoCommit(false);
      try (var query = lockConnection.prepareStatement("""
          SELECT guest_id FROM guest WHERE guest_id = ? FOR UPDATE
          """)) {
        query.setLong(1, guestId);
        try (var row = query.executeQuery()) {
          assertThat(row.next()).isTrue();
        }
      }

      var firstTab = requests.submit(() -> revisitAt(guestCookie, REVISIT_AT));
      var secondTab = requests.submit(() -> revisitAt(guestCookie, REVISIT_AT));
      // 두 요청이 직전 접속 시각을 읽기 전에 같은 행 잠금을 기다리게 한다.
      try {
        await().atMost(Duration.ofSeconds(10)).until(() -> waitingRevisitQueries() == 2L);
      } finally {
        lockConnection.rollback();
      }
      firstTab.get(10, TimeUnit.SECONDS);
      secondTab.get(10, TimeUnit.SECONDS);
    }

    assertThat(revisitsOn(ISSUE_DATE)).isZero();
    assertThat(revisitsOn(REVISIT_DATE)).isEqualTo(1L);
    assertThat(issuedOn(ISSUE_DATE)).isEqualTo(1L);
    assertVisitRenewal(guestId);
  }

  @Test
  @DisplayName("며칠 뒤 돌아온 게스트는 실제 접속일에만 재방문 한 건으로 집계한다")
  void countsRevisitOnlyOnTheActualDayAfterSeveralDaysAway() throws Exception {
    Cookie guestCookie = signUp("며칠뒤재방문");
    LocalDate returnedDate = REVISIT_DATE.plusDays(3);
    Instant returnedAt = returnedDate.atTime(10, 0).atZone(SEOUL).toInstant();

    revisitAt(guestCookie, returnedAt);
    revisitAt(guestCookie, returnedAt.plusSeconds(45));

    assertThat(revisitsOn(returnedDate)).isEqualTo(1L);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM daily_guest_revisit", Long.class))
        .isEqualTo(1L);
  }

  @Test
  @DisplayName("PostgreSQL이 집계 저장을 거부해도 가입과 접속 갱신은 커밋된다")
  void keepsGuestAndVisitCommittedWhenStatisticsWriteFails(CapturedOutput output) throws Exception {
    // PostgreSQL 제약으로 집계 쓰기만 실패시킨다.
    var transaction = new TransactionTemplate(transactionManager);
    transaction.executeWithoutResult(status -> {
      jdbc.execute("""
          ALTER TABLE daily_guest_issuance ADD CONSTRAINT reject_test_issuance CHECK (issued_count = 0)
          """);
      jdbc.execute("""
          ALTER TABLE daily_guest_revisit ADD CONSTRAINT reject_test_revisit CHECK (revisit_count = 0)
          """);
    });

    try {
      Cookie guestCookie = signUp("집계오류게스트");
      long guestId = guestIdOf("집계오류게스트");
      assertThat(issuedOn(ISSUE_DATE)).isZero();
      assertThat(jdbc.queryForObject("""
          SELECT count(*) FROM guest_setting WHERE guest_id = ?
          """, Long.class, guestId)).isEqualTo(1L);

      revisitAt(guestCookie, REVISIT_AT);
      assertVisitRenewal(guestId);
      assertThat(revisitsOn(REVISIT_DATE)).isZero();
      assertThat(output.getAll()).contains("reject_test_issuance", "reject_test_revisit");
    } finally {
      transaction.executeWithoutResult(status -> {
        jdbc.execute("ALTER TABLE daily_guest_issuance DROP CONSTRAINT reject_test_issuance");
        jdbc.execute("ALTER TABLE daily_guest_revisit DROP CONSTRAINT reject_test_revisit");
      });
    }
  }

  private Cookie signUp(String nickname) throws Exception {
    LocalDateTime localTime = LocalDateTime.ofInstant(ISSUE_AT, ZoneId.systemDefault());
    try (var time = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
      time.when(LocalDateTime::now).thenReturn(localTime);
      return mvc.perform(post("/api/v1/guests/signup").contentType("application/json")
              .content("""
                  {"nickname":"%s"}
                  """.formatted(nickname)))
          .andExpect(status().isNoContent())
          .andExpect(cookie().exists("guestId"))
          .andReturn().getResponse().getCookie("guestId");
    }
  }

  private Cookie revisitAt(Cookie guestCookie, Instant at) throws Exception {
    LocalDateTime localTime = LocalDateTime.ofInstant(at, ZoneId.systemDefault());
    try (var time = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
      time.when(LocalDateTime::now).thenReturn(localTime);
      return mvc.perform(post("/api/v1/guests/me").cookie(guestCookie))
          .andExpect(status().isOk())
          .andExpect(cookie().value("guestId", guestCookie.getValue()))
          .andReturn().getResponse().getCookie("guestId");
    }
  }

  private long guestIdOf(String nickname) {
    return jdbc.queryForObject("SELECT guest_id FROM guest WHERE nickname = ?", Long.class, nickname);
  }

  private long waitingRevisitQueries() {
    return jdbc.queryForObject("""
        SELECT count(*) FROM pg_stat_activity
        WHERE application_name = ? AND wait_event_type = 'Lock'
          AND lower(query) LIKE '%last_seen_at%' AND lower(query) LIKE '%for%update%'
        """, Long.class, SCHEMA);
  }

  private long issuedOn(LocalDate date) {
    return jdbc.queryForObject("""
        SELECT COALESCE(MAX(issued_count), 0) FROM daily_guest_issuance WHERE stat_date = ?
        """, Long.class, date);
  }

  private long revisitsOn(LocalDate date) {
    return jdbc.queryForObject("""
        SELECT COALESCE(MAX(revisit_count), 0) FROM daily_guest_revisit WHERE stat_date = ?
        """, Long.class, date);
  }

  private void assertVisitRenewal(long guestId) {
    jdbc.queryForObject("SELECT last_seen_at, expires_at FROM guest WHERE guest_id = ?", (row, i) -> {
      assertThat(row.getObject("last_seen_at", OffsetDateTime.class).toInstant())
          .isEqualTo(REVISIT_AT);
      assertThat(row.getObject("expires_at", OffsetDateTime.class).toInstant())
          .isEqualTo(REVISIT_AT.atZone(ZoneId.systemDefault()).plusDays(30).toInstant());
      return guestId;
    }, guestId);
  }
}
