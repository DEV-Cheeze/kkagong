package kkagong.be.domain.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mockStatic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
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
import kkagong.be.domain.guest.service.GuestExpirationScheduler;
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
    "kkagong.guest.expiration-cleanup-cron=-",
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
  private static final String PERIOD_PATH = "/api/v1/admin/statistics/period";
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 15);
  private static final LocalDate YESTERDAY = TODAY.minusDays(1);
  private static final Instant MIDNIGHT = TODAY.atStartOfDay(SEOUL).toInstant();
  private static final Instant NOW = MIDNIGHT.plusSeconds(120);
  private static final TimerDurations DURATIONS = new TimerDurations(1500, 300, 900);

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
  private GuestExpirationScheduler expirationScheduler;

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
  void clearStatistics() {
    new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
      dailyStatistics.deleteAllInBatch();
      jdbc.update("DELETE FROM daily_guest_issuance");
      jdbc.update("DELETE FROM daily_guest_revisit");
      jdbc.update("DELETE FROM daily_service_activity_peak");
    });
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

  @Test
  @DisplayName("V14 PostgreSQL에서 조회·비교 기간을 각각 주·월 단위로 집계한다")
  void queriesWeeklyAndMonthlyStatisticsWithinEachPeriod() throws Exception {
    LocalDate from = LocalDate.of(2026, 11, 29);
    LocalDate monday = from.plusDays(1);
    LocalDate monthStart = monday.plusDays(1);
    LocalDate to = monthStart.plusDays(1);
    Instant now = seoulTime(to, 12);
    doReturn(now).when(clock).instant();

    Instant mondayPeakAt = seoulTime(monday, 11);
    Instant monthPeakAt = seoulTime(monthStart, 10);
    new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
      // 조회 범위 밖 발급분은 종료일까지의 누적값과 기간 내 발급 합계를 구분하는 데 사용한다.
      saveIssuance(from.minusDays(20), 9);
      saveIssuance(to.plusDays(1), 100);
      savePeriodActivity(from.minusDays(1), 3, 2, 1, 5, seoulTime(from.minusDays(1), 9));
      savePeriodActivity(from, 5, 1, 4, 12, seoulTime(from, 10));
      savePeriodActivity(monday, 7, 0, 7, 22, mondayPeakAt);
      savePeriodActivity(monthStart, 11, 6, 6, 22, monthPeakAt);
      saveIssuance(to, 2);
      saveFinalizedFocus(monday, 1, 600_000L);
      saveFinalizedFocus(monthStart, 3, 5_400_000L);
    });

    // 마감한 날짜들과 함께 조회할 오늘의 DB 반영분을 저장한다.
    Instant todayAsOf = now.minusSeconds(30);
    saveFocus(createGuest(), to, 600_000L, todayAsOf);

    var weekly = readPeriod(from, to, "WEEK");
    var weeks = weekly.path("current").path("buckets");
    assertThat(weeks.size()).isEqualTo(2);
    assertBucket(weeks.path(0), from, from, 5, 1.0);
    var lastWeek = weeks.path(1);
    assertBucket(lastWeek, monday, to, 20, 3.0);
    assertThat(lastWeek.path("activityPeak").path("openRoomCount").asInt()).isEqualTo(7);
    assertThat(lastWeek.path("activityPeak").path("connectedGuestCount").asLong()).isEqualTo(22);
    assertThat(Instant.parse(lastWeek.path("activityPeak").path("openRoomAt").asString()))
        .isEqualTo(mondayPeakAt);
    assertThat(Instant.parse(lastWeek.path("activityPeak").path("connectedGuestAt").asString()))
        .isEqualTo(mondayPeakAt);
    assertBucketFocus(lastWeek, 5.0 / 3, 6_600_000L, 1_320_000.0, todayAsOf);

    var monthly = readPeriod(from, to, "MONTH");
    var months = monthly.path("current").path("buckets");
    assertThat(months.size()).isEqualTo(2);
    assertBucket(months.path(0), from, monday, 12, 0.5);
    var lastMonth = months.path(1);
    assertBucket(lastMonth, monthStart, to, 13, 6.0);
    assertThat(lastMonth.path("activityPeak").path("openRoomCount").asInt()).isEqualTo(6);
    assertThat(lastMonth.path("activityPeak").path("connectedGuestCount").asLong()).isEqualTo(22);
    assertThat(Instant.parse(lastMonth.path("activityPeak").path("openRoomAt").asString()))
        .isEqualTo(monthPeakAt);
    assertThat(Instant.parse(lastMonth.path("activityPeak").path("connectedGuestAt").asString()))
        .isEqualTo(monthPeakAt);
    assertBucketFocus(lastMonth, 2.0, 6_000_000L, 1_500_000.0, todayAsOf);

    for (var period : List.of(weekly, monthly)) {
      var previous = period.path("previous").path("buckets");
      assertThat(previous.size()).isEqualTo(1);
      assertBucket(previous.path(0), from.minusDays(4), from.minusDays(1), 3, 2.0);
      assertCumulativeIssuances(period, 37, 12);
    }
  }

  @Test
  @DisplayName("실제 PostgreSQL에서 게스트 삭제·만료 정리와 90일 통계 정리 이후 발급 이력을 유지한다")
  void keepsCumulativeIssuancesAfterDeletionExpirationAndStatisticsCleanup() throws Exception {
    LocalDate issueDate = TODAY.minusDays(100);
    Instant issueTime = seoulTime(issueDate, 12);
    LocalDateTime issuedAt = LocalDateTime.ofInstant(issueTime, ZoneId.systemDefault());
    LocalDateTime expiredAt = issuedAt.plusDays(31);
    assertCumulativeIssuances(readPeriod(YESTERDAY, TODAY, "DAY"), 0, 0);

    try (var time = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
      time.when(LocalDateTime::now).thenReturn(issuedAt);
      doReturn(issueTime).when(clock).instant();
      var deleted = signUpGuest("누적삭제");
      var expired = signUpGuest("누적만료");
      doReturn(NOW).when(clock).instant();
      assertCumulativeIssuances(readPeriod(YESTERDAY, TODAY, "DAY"), 2, 2);

      // 발급일은 과거로 두고, 본인 삭제 요청에 사용하는 세션만 현재 시각에 유효하게 설정한다.
      new TransactionTemplate(transactionManager).executeWithoutResult(ignored -> jdbc.update("""
          UPDATE guest_session SET expires_at = CURRENT_TIMESTAMP + INTERVAL '1 day' WHERE guest_id = ?
          """, deleted.id()));
      // 실제 자료 삭제 API가 게스트와 설정을 함께 정리해도 발급 이력은 유지한다.
      mvc.perform(delete("/api/v1/guests/me").cookie(deleted.cookie()))
          .andExpect(status().isNoContent());
      assertThat(guests.existsById(deleted.id())).isFalse();
      assertThat(guests.existsById(expired.id())).isTrue();
      assertCumulativeIssuances(readPeriod(YESTERDAY, TODAY, "WEEK"), 2, 2);

      time.when(LocalDateTime::now).thenReturn(expiredAt);
      expirationScheduler.deleteExpiredGuests();
      assertThat(guests.existsById(expired.id())).isFalse();
    }

    // 90일 보관 기한을 지난 날짜에도 발급 합계는 계속 보관한다.
    statisticsCleanup.deleteExpiredDailyStatistics();
    assertThat(jdbc.queryForObject("SELECT issued_count FROM daily_guest_issuance WHERE stat_date = ?",
        Long.class, issueDate)).isEqualTo(2L);
    assertCumulativeIssuances(readPeriod(YESTERDAY, TODAY, "MONTH"), 2, 2);
  }

  private JsonNode readPeriod(LocalDate from, LocalDate to, String unit) throws Exception {
    var result = mvc.perform(get(PERIOD_PATH).session(adminSession)
            .param("from", from.toString()).param("to", to.toString()).param("unit", unit))
        .andExpect(status().isOk()).andReturn();
    return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
  }

  private void saveIssuance(LocalDate date, long count) {
    jdbc.update("INSERT INTO daily_guest_issuance (stat_date, issued_count) VALUES (?, ?)", date, count);
  }

  private void savePeriodActivity(LocalDate date, long issued, long revisits,
      int rooms, long guests, Instant sampledAt) {
    saveIssuance(date, issued);
    jdbc.update("INSERT INTO daily_guest_revisit (stat_date, revisit_count) VALUES (?, ?)", date, revisits);
    var observation = sampledAt.atOffset(ZoneOffset.UTC);
    jdbc.update("""
        INSERT INTO daily_service_activity_peak
          (stat_date, peak_open_room_count, peak_open_room_at,
           peak_connected_guest_count, peak_connected_guest_at)
        VALUES (?, ?, ?, ?, ?)
        """, date, rooms, observation, guests, observation);
  }

  private void saveFinalizedFocus(LocalDate date, long qualifiedGuests, long focusMs) {
    jdbc.update("""
        INSERT INTO daily_focus_statistics
          (stat_date, qualified_guest_count, total_focus_ms, as_of, finalized_at)
        VALUES (?, ?, ?, ?, ?)
        """, date, qualifiedGuests, focusMs, seoulTime(date, 22).atOffset(ZoneOffset.UTC),
        seoulTime(date.plusDays(1), 0).atOffset(ZoneOffset.UTC));
  }

  private void assertBucket(JsonNode bucket, LocalDate from, LocalDate to, long issued, double revisits) {
    assertThat(bucket.path("from").asString()).isEqualTo(from.toString());
    assertThat(bucket.path("to").asString()).isEqualTo(to.toString());
    assertThat(bucket.path("issuedCount").asLong()).isEqualTo(issued);
    assertThat(bucket.path("averageDailyRevisitCount").asDouble()).isEqualTo(revisits);
  }

  private void assertBucketFocus(JsonNode bucket, double averageGuests, long totalFocusMs,
      double averageFocusMs, Instant asOf) {
    assertThat(bucket.path("status").asString()).isEqualTo("IN_PROGRESS");
    var focus = bucket.path("focus");
    assertThat(focus.path("averageDailyQualifiedGuestCount").asDouble()).isEqualTo(averageGuests);
    assertThat(focus.path("totalFocusMs").asLong()).isEqualTo(totalFocusMs);
    assertThat(focus.path("averageFocusMs").asDouble()).isEqualTo(averageFocusMs);
    assertThat(Instant.parse(focus.path("asOf").asString())).isEqualTo(asOf);
  }

  private void assertCumulativeIssuances(JsonNode data, long current, long previous) {
    var currentCount = data.path("current").path("cumulativeIssuedCount");
    var previousCount = data.path("previous").path("cumulativeIssuedCount");
    assertThat(currentCount.isIntegralNumber()).isTrue();
    assertThat(currentCount.asLong()).isEqualTo(current);
    assertThat(previousCount.isIntegralNumber()).isTrue();
    assertThat(previousCount.asLong()).isEqualTo(previous);
  }

  private TestGuest signUpGuest(String nickname) throws Exception {
    var result = mvc.perform(post("/api/v1/guests/signup").contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("nickname", nickname))))
        .andExpect(status().isNoContent()).andReturn();
    long id = jdbc.queryForObject("SELECT guest_id FROM guest WHERE nickname = ?", Long.class, nickname);
    testGuestIds.add(id);
    return new TestGuest(id, result.getResponse().getCookie("guestId"));
  }

  private record TestGuest(long id, Cookie cookie) {
  }

  private static Instant seoulTime(LocalDate date, int hour) {
    return date.atTime(hour, 0).atZone(SEOUL).toInstant();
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
