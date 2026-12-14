package kkagong.be.domain.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import kkagong.be.domain.admin.repository.DailyFocusStatisticsRepository;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.guest.service.ChunkWriter;
import kkagong.be.domain.guest.service.FocusSettlementScheduler;
import kkagong.be.domain.guest.service.FocusSettlementService;
import kkagong.be.domain.guest.service.GuestDeletionService;
import kkagong.be.domain.guest.service.InMemoryVisitStore;
import kkagong.be.domain.timer.entity.TimerDurations;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.entity.TimerState.Phase;
import kkagong.be.domain.timer.entity.TimerState.Status;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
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
import org.springframework.scheduling.TaskScheduler;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@EnabledIfEnvironmentVariable(named = "ADMIN_STATISTICS_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(properties = {
    "spring.jpa.show-sql=false",
    "spring.datasource.hikari.connection-init-sql=SET lock_timeout TO '1s'",
    "kkagong.admin.bootstrap.login-id=focus-statistics-admin",
    "kkagong.admin.bootstrap.password=focus-statistics-test-password"
})
@AutoConfigureTestDatabase(replace = Replace.NONE)
@AutoConfigureMockMvc
@ActiveProfiles("postgresql")
@Import(AdminDailyFocusStatisticsPostgresIntegrationTest.TestClockConfig.class)
@TestInstance(Lifecycle.PER_CLASS)
@MockitoBean(name = "focusSettlementTaskScheduler", types = TaskScheduler.class, enforceOverride = true)
@MockitoBean(name = "focusPersistenceTaskScheduler", types = TaskScheduler.class, enforceOverride = true)
@MockitoBean(name = "adminStatisticsTaskScheduler", types = TaskScheduler.class, enforceOverride = true)
class AdminDailyFocusStatisticsPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("ADMIN_STATISTICS_POSTGRES_URL");
  private static final String POSTGRES_USER =
      System.getenv().getOrDefault("ADMIN_STATISTICS_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD =
      System.getenv().getOrDefault("ADMIN_STATISTICS_POSTGRES_PASSWORD", "");
  private static final String SCHEMA = "focus_stats_" + UUID.randomUUID().toString().replace("-", "");
  private static final String AUTH_PATH = "/api/v1/admin/auth";
  private static final String FOCUS_PATH = "/api/v1/admin/statistics/focus";
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 15);
  private static final LocalDate YESTERDAY = TODAY.minusDays(1);
  private static final Instant MIDNIGHT = TODAY.atStartOfDay(SEOUL).toInstant();
  private static final Instant NOW = MIDNIGHT.plusSeconds(120);
  private static final TimerDurations DURATIONS = new TimerDurations(25, 5, 15);

  private final List<Long> testGuestIds = new ArrayList<>();
  private MockHttpSession adminSession;

  @Autowired
  private MockMvc mvc;

  @Autowired
  private ObjectMapper objectMapper;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private DataSource dataSource;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @Autowired
  private GuestRepository guests;

  @Autowired
  private GuestDeletionService guestDeletion;

  @Autowired
  private DailyFocusStatisticsRepository dailyStatistics;

  @Autowired
  private FocusSettlementScheduler focusPersistence;

  @Autowired
  private FocusSettlementService focusSettlement;

  @Autowired
  private AdminStatisticsSamplingScheduler statisticsCleanup;

  @Autowired
  private InMemoryTimerStore timerStore;

  @Autowired
  private InMemoryVisitStore visitStore;

  @MockitoSpyBean(name = "focusStatisticsTestClock")
  private Clock clock;

  @MockitoSpyBean
  private ChunkWriter chunkWriter;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> POSTGRES_URL
        + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
  }

  @BeforeAll
  void logInAsAdministrator() throws Exception {
    var csrfResult = mvc.perform(get(AUTH_PATH + "/csrf")).andExpect(status().isOk()).andReturn();
    var csrf = objectMapper.readTree(csrfResult.getResponse().getContentAsString()).path("data");
    var session = (MockHttpSession) csrfResult.getRequest().getSession(false);
    var body = objectMapper.writeValueAsString(Map.of(
        "loginId", "focus-statistics-admin", "password", "focus-statistics-test-password"));
    var login = mvc.perform(post(AUTH_PATH + "/login").session(session)
            .header(csrf.path("headerName").asString(), csrf.path("token").asString())
            .contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isNoContent()).andReturn();
    adminSession = (MockHttpSession) login.getRequest().getSession(false);
  }

  @BeforeEach
  void clearFinalizedStatistics() {
    dailyStatistics.deleteAllInBatch();
  }

  @AfterEach
  void deleteTestGuests() {
    testGuestIds.forEach(guestDeletion::deleteGuest);
    testGuestIds.clear();
  }

  @AfterAll
  static void dropTestSchema() {
    var cleanup = new JdbcTemplate(
        new DriverManagerDataSource(POSTGRES_URL, POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  @DisplayName("V14에서 서울 기준 오늘의 10분 경계·인원·합계·평균과 DB 반영 시각을 조회한다")
  void aggregatesTodayAtTenMinuteBoundary() throws Exception {
    assertThat(jdbc.queryForObject("""
        SELECT success FROM flyway_schema_history WHERE version = '14'
        """, Boolean.class)).isTrue();
    mvc.perform(get(FOCUS_PATH)).andExpect(status().isUnauthorized());

    long belowThreshold = createGuest();
    Instant asOf = NOW.minusSeconds(10);
    saveFocus(belowThreshold, TODAY, 599_999L, asOf);
    saveFocus(createGuest(), TODAY, 600_000L, asOf.minusSeconds(10));
    saveFocus(createGuest(), TODAY, 1_800_000L, asOf.minusSeconds(5));
    saveFocus(belowThreshold, YESTERDAY, 3_600_000L, NOW);

    var today = readFocus(null);
    assertThat(today.path("focusDate").asString()).isEqualTo(TODAY.toString());
    assertThat(today.path("status").asString()).isEqualTo("IN_PROGRESS");
    assertThat(today.path("qualifiedGuestCount").asLong()).isEqualTo(2);
    assertThat(today.path("totalFocusMs").asLong()).isEqualTo(2_400_000L);
    assertThat(today.path("averageFocusMs").asDouble()).isEqualTo(1_200_000.0);
    assertThat(Instant.parse(today.path("asOf").asString())).isEqualTo(asOf);
    assertThat(dailyStatistics.existsById(TODAY)).isFalse();
  }

  @Test
  @DisplayName("오늘의 무기록과 DB에 기록이 있는 0명을 구분한다")
  void distinguishesNoRecordFromZeroQualifiedGuests() throws Exception {
    var empty = readFocus(TODAY);
    assertThat(empty.path("status").asString()).isEqualTo("IN_PROGRESS");
    assertThat(empty.path("qualifiedGuestCount").isNull()).isTrue();
    assertThat(empty.path("totalFocusMs").isNull()).isTrue();
    assertThat(empty.path("averageFocusMs").isNull()).isTrue();
    assertThat(empty.path("asOf").isNull()).isTrue();

    Instant asOf = NOW.minusSeconds(15);
    saveFocus(createGuest(), TODAY, 599_999L, asOf);
    var observed = readFocus(TODAY);
    assertThat(observed.path("status").asString()).isEqualTo("IN_PROGRESS");
    assertThat(observed.path("qualifiedGuestCount").isIntegralNumber()).isTrue();
    assertThat(observed.path("qualifiedGuestCount").asLong()).isZero();
    assertThat(observed.path("totalFocusMs").isIntegralNumber()).isTrue();
    assertThat(observed.path("totalFocusMs").asLong()).isZero();
    assertThat(observed.path("averageFocusMs").isNull()).isTrue();
    assertThat(Instant.parse(observed.path("asOf").asString())).isEqualTo(asOf);
  }

  @Test
  @DisplayName("자정 전 미정산분과 청크 저장 중 남은 미저장분이 끝난 뒤 일별 통계를 확정한다")
  void waitsForUnsettledAndPendingFocusBeforeFinalizing() throws Exception {
    long guestId = createGuest();
    var id = new DailyFocusId(guestId, YESTERDAY);
    saveFocus(guestId, YESTERDAY, 570_000L, MIDNIGHT.minusSeconds(60));

    startFocus(guestId, MIDNIGHT.minusSeconds(10));
    assertThat(visitStore.pendingWritesGuestIds()).isEmpty();
    focusPersistence.persistPendingFocus();
    assertStillInProgress(YESTERDAY);

    settleAndStop(guestId, MIDNIGHT);
    // 첫 스냅샷을 수집한 뒤 전날 집중 20초가 추가로 정산된다.
    doAnswer(invocation -> {
      startFocus(guestId, MIDNIGHT.minusSeconds(50));
      settleAndStop(guestId, MIDNIGHT.minusSeconds(30));
      return invocation.callRealMethod();
    }).doCallRealMethod().when(chunkWriter).saveChunk(anyList());

    focusPersistence.persistPendingFocus();
    assertThat(storedFocusMs(id)).isEqualTo(580_000L);
    assertThat(visitStore.pendingWritesGuestIds()).containsExactly(id);
    assertThat(visitStore.findAllRetryIds()).isEmpty();
    assertStillInProgress(YESTERDAY);

    focusPersistence.persistPendingFocus();
    assertThat(storedFocusMs(id)).isEqualTo(600_000L);
    assertThat(visitStore.pendingWritesGuestIds()).isEmpty();
    assertFinalized(YESTERDAY, 600_000L, NOW);
  }

  @Test
  @DisplayName("PostgreSQL 잠금 시간 초과로 재시도 중인 날짜는 저장 성공 뒤 확정한다")
  void waitsForSuccessfulRetryBeforeFinalizing() throws Exception {
    long guestId = createGuest();
    var id = new DailyFocusId(guestId, YESTERDAY);
    saveFocus(guestId, YESTERDAY, 590_000L, MIDNIGHT.minusSeconds(60));
    startFocus(guestId, MIDNIGHT.minusSeconds(20));
    settleAndStop(guestId, MIDNIGHT);

    // 게스트 행 잠금이 청크 저장의 FOR KEY SHARE를 실제 PostgreSQL에서 대기시킨다.
    try (var blocker = dataSource.getConnection()) {
      blocker.setAutoCommit(false);
      try {
        try (var statement = blocker.prepareStatement("SELECT guest_id FROM guest WHERE guest_id = ? FOR UPDATE")) {
          statement.setLong(1, guestId);
          try (var row = statement.executeQuery()) {
            assertThat(row.next()).isTrue();
          }
        }
        focusPersistence.persistPendingFocus();
        assertThat(visitStore.findAllRetryIds()).containsExactly(id);
        assertThat(visitStore.pendingWritesGuestIds()).containsExactly(id);
        assertThat(storedFocusMs(id)).isEqualTo(590_000L);
        assertStillInProgress(YESTERDAY);
      } finally {
        blocker.rollback();
      }
    }

    doReturn(NOW.plusSeconds(59)).when(clock).instant();
    focusPersistence.persistPendingFocus();
    focusPersistence.retryPendingFocus();
    assertThat(visitStore.findAllRetryIds()).containsExactly(id);
    assertStillInProgress(YESTERDAY);

    Instant retryAt = NOW.plusSeconds(60);
    doReturn(retryAt).when(clock).instant();
    focusPersistence.retryPendingFocus();
    assertThat(visitStore.findAllRetryIds()).isEmpty();
    assertThat(visitStore.pendingWritesGuestIds()).isEmpty();
    assertThat(storedFocusMs(id)).isEqualTo(610_000L);
    assertFinalized(YESTERDAY, 610_000L, retryAt);
  }

  @Test
  @DisplayName("서울 자정에 정확히 90일 된 확정 통계만 제거하고 다시 만들지 않는다")
  void deletesFinalizedDaysAtSeoulNinetyDayBoundary() throws Exception {
    long guestId = createGuest();
    LocalDate oldestDate = TODAY.minusDays(90);
    LocalDate newerDate = oldestDate.plusDays(1);
    saveFocus(guestId, oldestDate, 600_000L, oldestDate.atStartOfDay(SEOUL).toInstant());
    saveFocus(guestId, newerDate, 900_000L, newerDate.atStartOfDay(SEOUL).toInstant());

    doReturn(MIDNIGHT.minusMillis(1)).when(clock).instant();
    focusPersistence.persistPendingFocus();
    statisticsCleanup.deleteExpiredDailyStatistics();
    assertThat(dailyStatistics.existsById(oldestDate)).isTrue();
    assertThat(dailyStatistics.existsById(newerDate)).isTrue();

    doReturn(MIDNIGHT).when(clock).instant();
    statisticsCleanup.deleteExpiredDailyStatistics();
    focusPersistence.persistPendingFocus();
    assertThat(dailyStatistics.existsById(oldestDate)).isFalse();
    assertThat(storedFocusMs(new DailyFocusId(guestId, oldestDate))).isEqualTo(600_000L);
    assertThat(readFocus(oldestDate).path("status").asString()).isEqualTo("NO_DATA");
    assertFinalized(newerDate, 900_000L, MIDNIGHT.minusMillis(1));
  }

  private long createGuest() {
    Guest guest = Guest.create(null, null, null);
    guest.assignToken(UUID.randomUUID().toString());
    long guestId = guests.saveAndFlush(guest).getGuestId();
    testGuestIds.add(guestId);
    return guestId;
  }

  private void saveFocus(long guestId, LocalDate date, long focusMs, Instant persistedAt) {
    new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> jdbc.update("""
        INSERT INTO daily_focus (guest_id, focus_date, total_focus_ms, last_modified_at)
        VALUES (?, ?, ?, ?)
        """, guestId, date, focusMs, persistedAt.atOffset(ZoneOffset.UTC)));
  }

  private long storedFocusMs(DailyFocusId id) {
    return jdbc.queryForObject("""
        SELECT total_focus_ms FROM daily_focus WHERE guest_id = ? AND focus_date = ?
        """, Long.class, id.getGuestId(), id.getFocusDate());
  }

  private JsonNode readFocus(LocalDate date) throws Exception {
    var request = get(FOCUS_PATH).session(adminSession);
    if (date != null) {
      request.param("date", date.toString());
    }
    var result = mvc.perform(request).andExpect(status().isOk()).andReturn();
    return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
  }

  private void assertStillInProgress(LocalDate date) throws Exception {
    assertThat(dailyStatistics.existsById(date)).isFalse();
    assertThat(readFocus(date).path("status").asString()).isEqualTo("IN_PROGRESS");
  }

  private void assertFinalized(LocalDate date, long focusMs, Instant finalizedAt) throws Exception {
    assertThat(dailyStatistics.findById(date)).hasValueSatisfying(statistic ->
        assertThat(statistic.getFinalizedAt()).isEqualTo(finalizedAt));
    var response = readFocus(date);
    assertThat(response.path("status").asString()).isEqualTo("FINALIZED");
    assertThat(response.path("qualifiedGuestCount").asLong()).isEqualTo(1);
    assertThat(response.path("totalFocusMs").asLong()).isEqualTo(focusMs);
    assertThat(response.path("averageFocusMs").asDouble()).isEqualTo((double) focusMs);
  }

  private void startFocus(long guestId, Instant startedAt) {
    timerStore.update(guestId, current -> readyFocus().start(UUID.randomUUID(), startedAt));
  }

  private void settleAndStop(long guestId, Instant stoppedAt) {
    focusSettlement.settle(guestId, stoppedAt);
    timerStore.update(guestId, current -> readyFocus());
  }

  private static TimerState readyFocus() {
    return new TimerState(null, Phase.FOCUS, Status.READY, DURATIONS.durationMs(Phase.FOCUS),
        null, null, null, DURATIONS, 0);
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class TestClockConfig {

    @Bean
    @Primary
    Clock focusStatisticsTestClock() {
      return Clock.fixed(NOW, ZoneOffset.UTC);
    }
  }
}
