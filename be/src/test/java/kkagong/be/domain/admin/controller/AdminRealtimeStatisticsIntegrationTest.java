package kkagong.be.domain.admin.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doReturn;

import io.micrometer.core.instrument.MockClock;
import io.micrometer.core.instrument.simple.SimpleConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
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
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import kkagong.be.domain.admin.dto.response.AdminPeriodStatisticsResponse.ActivityPeak;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.guest.service.GuestExpirationScheduler;
import kkagong.be.global.metrics.RecentHttpResponseTimes;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.Ordered;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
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
    "kkagong.guest.expiration-cleanup-cron=-",
    "kkagong.admin.bootstrap.login-id=",
    "kkagong.admin.bootstrap.password="
})
@AutoConfigureTestDatabase(replace = Replace.ANY)
@ActiveProfiles("test")
@TestInstance(Lifecycle.PER_CLASS)
@Import(AdminRealtimeStatisticsIntegrationTest.TestClocks.class)
@MockitoBean(name = "adminStatisticsTaskScheduler", types = TaskScheduler.class, enforceOverride = true)
class AdminRealtimeStatisticsIntegrationTest {

  private static final String REALTIME_PATH = "/api/v1/admin/statistics/realtime";
  private static final String PERIOD_PATH = "/api/v1/admin/statistics/period";
  private static final String ADMIN_AUTH_PATH = "/api/v1/admin/auth";
  private static final String ADMIN_LOGIN = "statistics-admin";
  private static final String MANAGER_LOGIN = "statistics-manager";
  private static final String PASSWORD = "statistics-test-password";
  private static final String TRACK_OBSERVATION_HEADER = "X-Test-Track-Realtime-Observation";
  private static final String RESPONSE_DURATION_HEADER = "X-Test-Realtime-Response-Ms";
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

  private final HttpClient http = HttpClient.newHttpClient();
  private final WebSocketStompClient stomp = new WebSocketStompClient(new StandardWebSocketClient());
  private final List<StompSession> sessions = new ArrayList<>();

  private String adminCookie;
  private String managerCookie;

  @LocalServerPort
  private int port;

  @Autowired
  private OperatorAccountRepository operatorAccounts;

  @Autowired
  private GuestRepository guests;

  @Autowired
  private GuestExpirationScheduler expirationScheduler;

  @Autowired
  private PasswordEncoder passwordEncoder;

  @Autowired
  private ObjectMapper objectMapper;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private GuestStompSessionRegistry sessionRegistry;

  @Autowired
  private RecentHttpResponseTimes responseTimes;

  @Autowired
  private MockClock responseClock;

  @Autowired
  private HttpObservationProbe httpObservations;

  @MockitoSpyBean(name = "realtimeTestClock")
  private Clock realtimeClock;

  @BeforeAll
  void createOperatorSessions() throws Exception {
    operatorAccounts.saveAndFlush(
        OperatorAccount.createInitialAdmin(ADMIN_LOGIN, passwordEncoder.encode(PASSWORD)));

    Guest guest = Guest.create(null, null, null);
    guest.assignToken("statistics-manager-guest-hash");
    long guestId = guests.saveAndFlush(guest).getGuestId();
    var manager = OperatorAccount.createManager(guestId);
    manager.registerManagerCredentials(MANAGER_LOGIN, passwordEncoder.encode(PASSWORD));
    operatorAccounts.saveAndFlush(manager);

    adminCookie = loginAs(ADMIN_LOGIN);
    managerCookie = loginAs(MANAGER_LOGIN);
    stomp.setDefaultHeartbeat(new long[]{0, 0});
  }

  @AfterAll
  void closeClients() {
    sessions.stream().filter(StompSession::isConnected).forEach(StompSession::disconnect);
    stomp.stop();
    http.close();
  }

  @Test
  @DisplayName("실시간 운영 통계는 관리자만 조회할 수 있다")
  void realtimeStatisticsRequireAdministrator() throws Exception {
    assertThat(send(request(REALTIME_PATH).header("Cookie", adminCookie)).statusCode())
        .isEqualTo(200);
    assertThat(send(request(REALTIME_PATH).header("Cookie", managerCookie)).statusCode())
        .isEqualTo(403);
    assertThat(send(request(REALTIME_PATH)).statusCode()).isEqualTo(401);
  }

  @Test
  @DisplayName("기간별 운영 통계는 관리자만 조회할 수 있다")
  void periodStatisticsRequireAdministrator() throws Exception {
    assertThat(send(request(PERIOD_PATH).header("Cookie", adminCookie)).statusCode())
        .isEqualTo(200);
    assertThat(send(request(PERIOD_PATH).header("Cookie", managerCookie)).statusCode())
        .isEqualTo(403);
    assertThat(send(request(PERIOD_PATH)).statusCode()).isEqualTo(401);
  }

  @Test
  @DisplayName("날짜를 생략하면 서울 기준 오늘을 일 단위로 조회한다")
  void defaultsPeriodToSeoulToday() throws Exception {
    doReturn(Instant.parse("2026-11-30T15:00:00Z")).when(realtimeClock).instant();

    var response = send(request(PERIOD_PATH).header("Cookie", adminCookie));
    assertThat(response.statusCode()).isEqualTo(200);
    var data = objectMapper.readTree(response.body()).path("data");
    assertThat(data.path("unit").asString()).isEqualTo("DAY");
    assertDateRange(data.path("current"), "2026-12-01", "2026-12-01", 1);
    assertDateRange(data.path("previous"), "2026-11-30", "2026-11-30", 1);
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {"DAY", "WEEK", "MONTH"})
  @DisplayName("양끝을 포함한 30일을 허용하고 직전 30일을 비교 기간으로 반환한다")
  void acceptsThirtyDaysAndCalculatesPreviousPeriod(String unit) throws Exception {
    var response = send(request(PERIOD_PATH + "?from=2026-11-15&to=2026-12-14&unit=" + unit)
        .header("Cookie", adminCookie));

    assertThat(response.statusCode()).isEqualTo(200);
    var data = objectMapper.readTree(response.body()).path("data");
    assertThat(data.path("unit").asString()).isEqualTo(unit);
    assertDateRange(data.path("current"), "2026-11-15", "2026-12-14", 30);
    assertDateRange(data.path("previous"), "2026-10-16", "2026-11-14", 30);
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {
      "from=2026-11-14&to=2026-12-14",
      "from=2026-12-14&to=2026-12-08",
      "unit=YEAR"
  })
  @DisplayName("31일 기간과 역전된 날짜, 지원하지 않는 단위는 400을 반환한다")
  void rejectsInvalidPeriodRequests(String query) throws Exception {
    var response = send(request(PERIOD_PATH + "?" + query).header("Cookie", adminCookie));

    assertThat(response.statusCode()).isEqualTo(400);
  }

  @Test
  @DisplayName("조회·비교 기간의 날짜별 발급·재방문과 두 최고값의 관측 시각을 반환한다")
  void returnsDailyActivityForCurrentAndPreviousPeriods() throws Exception {
    LocalDate from = LocalDate.of(2025, 8, 1);
    LocalDate today = from.plusDays(1);
    LocalDate previousFrom = from.minusDays(2);
    doReturn(atSeoulHour(today, 18)).when(realtimeClock).instant();

    var currentPeak = new ActivityPeak(4, atSeoulHour(today, 10), 23, atSeoulHour(today, 14));
    var previousPeak = new ActivityPeak(2, atSeoulHour(previousFrom, 13),
        15, atSeoulHour(previousFrom, 9));
    saveDailyActivity(today, 11, 6, currentPeak);
    saveDailyActivity(previousFrom, 7, 3, previousPeak);

    var data = readPeriod(from, today);
    var currentDays = data.path("current").path("days");
    assertThat(currentDays.size()).isEqualTo(2);
    assertThat(currentDays.path(0).path("date").asString()).isEqualTo(from.toString());
    assertThat(currentDays.path(1).path("date").asString()).isEqualTo(today.toString());
    assertDailyActivity(currentDays.path(1), 11, 6, currentPeak);

    var previousDays = data.path("previous").path("days");
    assertThat(previousDays.size()).isEqualTo(2);
    assertThat(previousDays.path(0).path("date").asString()).isEqualTo(previousFrom.toString());
    assertThat(previousDays.path(1).path("date").asString()).isEqualTo(from.minusDays(1).toString());
    assertDailyActivity(previousDays.path(0), 7, 3, previousPeak);
  }

  @Test
  @DisplayName("수집 공백은 null로 반환하고 관측된 0은 그대로 반환한다")
  void distinguishesMissingDailyStatisticsFromObservedZero() throws Exception {
    LocalDate today = LocalDate.of(2025, 8, 10);
    Instant observedAt = atSeoulHour(today, 10);
    doReturn(atSeoulHour(today, 12)).when(realtimeClock).instant();

    var zeroPeak = new ActivityPeak(0, observedAt, 0, observedAt);
    saveDailyActivity(today, 0, 0, zeroPeak);
    saveDailyFocus(createFocusGuest(), today, 599_999L, observedAt);

    var data = readPeriod(today, today);
    var observed = data.path("current").path("days").path(0);
    assertDailyActivity(observed, 0, 0, zeroPeak);
    assertThat(observed.path("focus").path("qualifiedGuestCount").isIntegralNumber()).isTrue();
    assertThat(observed.path("focus").path("qualifiedGuestCount").asLong()).isZero();
    assertThat(observed.path("focus").path("totalFocusMs").isIntegralNumber()).isTrue();
    assertThat(observed.path("focus").path("totalFocusMs").asLong()).isZero();
    assertThat(observed.path("focus").path("averageFocusMs").isNull()).isTrue();

    var missing = data.path("previous").path("days").path(0);
    assertThat(missing.path("date").asString()).isEqualTo(today.minusDays(1).toString());
    assertThat(missing.path("issuedCount").isNull()).isTrue();
    assertThat(missing.path("revisitCount").isNull()).isTrue();
    assertThat(missing.path("activityPeak").isNull()).isTrue();
    assertThat(missing.path("focus").path("qualifiedGuestCount").isNull()).isTrue();
    assertThat(missing.path("focus").path("totalFocusMs").isNull()).isTrue();
    assertThat(missing.path("focus").path("averageFocusMs").isNull()).isTrue();
    assertThat(missing.path("focus").path("status").asString()).isEqualTo("NO_DATA");
  }

  @Test
  @DisplayName("오늘은 DB 반영분을 집계 중으로 반환하고 마감한 날짜는 확정값을 사용한다")
  void distinguishesInProgressAndFinalizedFocusStatistics() throws Exception {
    LocalDate today = LocalDate.of(2025, 8, 20);
    LocalDate yesterday = today.minusDays(1);
    Instant now = atSeoulHour(today, 12);
    Instant todayAsOf = now.minusSeconds(30);
    Instant finalizedAsOf = atSeoulHour(yesterday, 22);
    doReturn(now).when(realtimeClock).instant();

    long guestId = createFocusGuest();
    saveDailyFocus(guestId, today, 600_000L, todayAsOf.minusSeconds(15));
    saveDailyFocus(createFocusGuest(), today, 1_800_000L, todayAsOf);
    // 마감값과 다른 원본 기록을 저장해, 조회에서 확정값을 우선하는지 확인한다.
    saveDailyFocus(guestId, yesterday, 7_200_000L, finalizedAsOf.plusSeconds(30));
    saveFinalizedFocus(yesterday, 3, 4_500_000L, finalizedAsOf);

    var data = readPeriod(today, today);
    var inProgress = data.path("current").path("days").path(0).path("focus");
    assertThat(inProgress.path("focusDate").asString()).isEqualTo(today.toString());
    assertThat(inProgress.path("status").asString()).isEqualTo("IN_PROGRESS");
    assertThat(inProgress.path("qualifiedGuestCount").asLong()).isEqualTo(2);
    assertThat(inProgress.path("totalFocusMs").asLong()).isEqualTo(2_400_000L);
    assertThat(inProgress.path("averageFocusMs").asDouble()).isEqualTo(1_200_000.0);
    assertThat(Instant.parse(inProgress.path("asOf").asString())).isEqualTo(todayAsOf);

    var finalized = data.path("previous").path("days").path(0).path("focus");
    assertThat(finalized.path("focusDate").asString()).isEqualTo(yesterday.toString());
    assertThat(finalized.path("status").asString()).isEqualTo("FINALIZED");
    assertThat(finalized.path("qualifiedGuestCount").asLong()).isEqualTo(3);
    assertThat(finalized.path("totalFocusMs").asLong()).isEqualTo(4_500_000L);
    assertThat(finalized.path("averageFocusMs").asDouble()).isEqualTo(1_500_000.0);
    assertThat(Instant.parse(finalized.path("asOf").asString())).isEqualTo(finalizedAsOf);
  }

  @Test
  @DisplayName("월요일 경계에서 기간별 발급·재방문·최고값·집중 통계를 집계한다")
  void aggregatesWeeklyStatisticsWithinEachPeriod() throws Exception {
    LocalDate from = LocalDate.of(2025, 9, 4);
    LocalDate to = LocalDate.of(2025, 9, 10);
    LocalDate friday = from.plusDays(1);
    LocalDate saturday = from.plusDays(2);
    LocalDate comparisonMonday = LocalDate.of(2025, 9, 1);
    doReturn(atSeoulHour(to.plusDays(2), 12)).when(realtimeClock).instant();

    // 두 기간 바로 바깥에도 같은 주의 기록이 있지만 집계에서 빠져야 한다.
    saveDailyGuestCounts(LocalDate.of(2025, 8, 27), 1_000, 1_000);
    saveDailyGuestCounts(to.plusDays(1), 2_000, 2_000);
    saveDailyGuestCounts(LocalDate.of(2025, 8, 29), 2, 1);
    saveDailyGuestCounts(LocalDate.of(2025, 9, 8), 12, 7);

    // 같은 주에 속한 비교 기간의 높은 값도 조회 기간의 최고값에 섞이지 않아야 한다.
    var comparisonPeak = new ActivityPeak(15, atSeoulHour(comparisonMonday, 10),
        42, atSeoulHour(comparisonMonday, 13));
    saveDailyActivity(comparisonMonday, 17, 9, comparisonPeak);
    saveFinalizedFocus(comparisonMonday, 5, 9_000_000L, atSeoulHour(comparisonMonday, 22));

    Instant firstRoomPeakAt = atSeoulHour(from, 10);
    Instant firstGuestPeakAt = atSeoulHour(friday, 14);
    saveDailyActivity(from, 4, 0, new ActivityPeak(8, firstRoomPeakAt, 11, atSeoulHour(from, 13)));
    saveDailyActivity(friday, 6, 6,
        new ActivityPeak(8, atSeoulHour(friday, 9), 20, firstGuestPeakAt));
    saveDailyActivity(saturday, 9, 3,
        new ActivityPeak(6, atSeoulHour(saturday, 10), 20, atSeoulHour(saturday, 8)));

    Instant latestFocusAsOf = atSeoulHour(saturday, 22);
    saveFinalizedFocus(from, 2, 1_200_000L, atSeoulHour(from, 21));
    saveFinalizedFocus(friday, 4, 7_200_000L, atSeoulHour(friday, 23));
    saveFinalizedFocus(saturday, 0, 0L, latestFocusAsOf);

    var data = readPeriod(from, to, "WEEK");
    var current = data.path("current").path("buckets");
    assertThat(current.size()).isEqualTo(2);
    var firstWeek = current.path(0);
    assertDateRange(firstWeek, "2025-09-04", "2025-09-07", 4);
    assertBucketGuestCounts(firstWeek, 19, 3.0);
    assertActivityPeak(firstWeek.path("activityPeak"),
        new ActivityPeak(8, firstRoomPeakAt, 20, firstGuestPeakAt));
    assertThat(firstWeek.path("status").asString()).isEqualTo("FINALIZED");

    var focus = firstWeek.path("focus");
    assertThat(focus.path("averageDailyQualifiedGuestCount").asDouble()).isEqualTo(2.0);
    assertThat(focus.path("totalFocusMs").asLong()).isEqualTo(8_400_000L);
    assertThat(focus.path("averageFocusMs").asDouble()).isEqualTo(1_400_000.0);
    assertThat(Instant.parse(focus.path("asOf").asString())).isEqualTo(latestFocusAsOf);

    assertDateRange(current.path(1), "2025-09-08", "2025-09-10", 3);
    assertBucketGuestCounts(current.path(1), 12, 7.0);

    var previous = data.path("previous").path("buckets");
    assertThat(previous.size()).isEqualTo(2);
    assertDateRange(previous.path(0), "2025-08-28", "2025-08-31", 4);
    assertBucketGuestCounts(previous.path(0), 2, 1.0);
    assertDateRange(previous.path(1), "2025-09-01", "2025-09-03", 3);
    assertBucketGuestCounts(previous.path(1), 17, 9.0);
    assertActivityPeak(previous.path(1).path("activityPeak"), comparisonPeak);
    assertThat(previous.path(1).path("focus").path("totalFocusMs").asLong()).isEqualTo(9_000_000L);
  }

  @Test
  @DisplayName("월말 경계에서 조회·비교 기간에 포함된 날만 각 달의 집계에 반영한다")
  void aggregatesCalendarMonthsWithinEachPeriod() throws Exception {
    LocalDate from = LocalDate.of(2025, 10, 16);
    LocalDate to = LocalDate.of(2025, 11, 1);
    doReturn(atSeoulHour(to.plusDays(2), 12)).when(realtimeClock).instant();

    saveDailyGuestCounts(LocalDate.of(2025, 9, 28), 1_000, 1_000);
    saveDailyGuestCounts(LocalDate.of(2025, 9, 29), 3, 1);
    saveDailyGuestCounts(LocalDate.of(2025, 9, 30), 5, 2);
    saveDailyGuestCounts(LocalDate.of(2025, 10, 1), 12, 9);
    saveDailyGuestCounts(from.minusDays(1), 7, 3);
    saveDailyGuestCounts(from, 4, 2);
    saveDailyGuestCounts(to.minusDays(1), 7, 6);
    saveDailyGuestCounts(to, 5, 7);
    saveDailyGuestCounts(to.plusDays(1), 2_000, 2_000);

    var data = readPeriod(from, to, "MONTH");
    var current = data.path("current").path("buckets");
    assertThat(current.size()).isEqualTo(2);
    assertDateRange(current.path(0), "2025-10-16", "2025-10-31", 16);
    assertBucketGuestCounts(current.path(0), 11, 4.0);
    assertDateRange(current.path(1), "2025-11-01", "2025-11-01", 1);
    assertBucketGuestCounts(current.path(1), 5, 7.0);

    var previous = data.path("previous").path("buckets");
    assertThat(previous.size()).isEqualTo(2);
    assertDateRange(previous.path(0), "2025-09-29", "2025-09-30", 2);
    assertBucketGuestCounts(previous.path(0), 8, 1.5);
    assertDateRange(previous.path(1), "2025-10-01", "2025-10-15", 15);
    assertBucketGuestCounts(previous.path(1), 19, 6.0);
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({"WEEK, 2025-12-09", "MONTH, 2026-02-02"})
  @DisplayName("주·월 집계에서 수집 공백과 0을 구분하고 서울 기준 오늘은 집계 중으로 표시한다")
  void distinguishesMissingZeroAndInProgressBuckets(String unit, LocalDate today) throws Exception {
    LocalDate observedDate = today.minusDays(2);
    Instant now = atSeoulHour(today, 0);
    Instant observedAt = atSeoulHour(observedDate, 10);
    doReturn(now).when(realtimeClock).instant();

    var zeroPeak = new ActivityPeak(0, observedAt, 0, observedAt);
    saveDailyActivity(observedDate, 0, 0, zeroPeak);
    saveFinalizedFocus(observedDate, 0, 0L, observedAt);

    var data = readPeriod(observedDate, today, unit);
    assertThat(Instant.parse(data.path("asOf").asString())).isEqualTo(now);
    var current = data.path("current").path("buckets");
    assertThat(current.size()).isEqualTo(2);
    var observed = current.path(0);
    assertDateRange(observed, observedDate.toString(), observedDate.toString(), 1);
    assertBucketGuestCounts(observed, 0, 0.0);
    assertActivityPeak(observed.path("activityPeak"), zeroPeak);
    var focus = observed.path("focus");
    assertThat(focus.path("averageDailyQualifiedGuestCount").isNumber()).isTrue();
    assertThat(focus.path("averageDailyQualifiedGuestCount").asDouble()).isZero();
    assertThat(focus.path("totalFocusMs").isIntegralNumber()).isTrue();
    assertThat(focus.path("totalFocusMs").asLong()).isZero();
    assertThat(focus.path("averageFocusMs").isNull()).isTrue();
    assertThat(observed.path("status").asString()).isEqualTo("FINALIZED");

    var inProgress = current.path(1);
    assertDateRange(inProgress, today.minusDays(1).toString(), today.toString(), 2);
    assertMissingBucketMetrics(inProgress);
    assertThat(inProgress.path("status").asString()).isEqualTo("IN_PROGRESS");

    var previous = data.path("previous").path("buckets");
    assertThat(previous.size()).isEqualTo(1);
    var missing = previous.path(0);
    assertDateRange(missing, observedDate.minusDays(3).toString(), observedDate.minusDays(1).toString(), 3);
    assertMissingBucketMetrics(missing);
    assertThat(missing.path("status").asString()).isEqualTo("NO_DATA");
  }

  @Test
  @DisplayName("두 기간의 종료일까지 기간 시작 전 발급을 포함해 누적하고 이후 발급은 제외한다")
  void sumsCumulativeIssuancesThroughEachPeriodEnd() throws Exception {
    LocalDate from = LocalDate.of(2024, 6, 10);
    LocalDate to = LocalDate.of(2024, 6, 12);

    saveDailyIssuance(LocalDate.of(2024, 1, 1), 11);
    saveDailyIssuance(from.minusDays(1), 3);
    saveDailyIssuance(from, 5);
    saveDailyIssuance(to, 7);
    saveDailyIssuance(to.plusDays(1), 100);

    var data = readPeriod(from, to);
    assertDateRange(data.path("current"), "2024-06-10", "2024-06-12", 3);
    assertDateRange(data.path("previous"), "2024-06-07", "2024-06-09", 3);
    assertCumulativeIssuedCounts(data, 26, 14);
  }

  @Test
  @DisplayName("게스트 자료 삭제와 만료 정리 후에도 실제 가입에서 기록된 발급 수가 유지된다")
  void retainsCumulativeIssuancesAfterGuestDeletionAndExpiration() throws Exception {
    // 실제 가입이 서울 자정을 지나더라도 두 기간의 종료일까지 모두 포함한다.
    LocalDate cutoff = LocalDate.now(SEOUL).plusDays(2);
    var before = readPeriod(cutoff, cutoff);
    long currentTotal = before.path("current").path("cumulativeIssuedCount").asLong() + 2;
    long previousTotal = before.path("previous").path("cumulativeIssuedCount").asLong() + 2;

    String deletedNickname = "집계삭제";
    String expiredNickname = "집계만료";
    String deletedCookie = signUp(Map.of("nickname", deletedNickname));
    signUp(Map.of("nickname", expiredNickname));
    long deletedId = guestIdOf(deletedNickname);
    long expiredId = guestIdOf(expiredNickname);
    assertCumulativeIssuedCounts(readPeriod(cutoff, cutoff), currentTotal, previousTotal);

    // Hibernate로 생성한 H2 FK에는 CASCADE가 적용되지 않아 설정 행을 먼저 정리한다.
    assertThat(jdbc.update("DELETE FROM guest_setting WHERE guest_id IN (?, ?)",
        deletedId, expiredId)).isEqualTo(2);

    var deletion = send(request("/api/v1/guests/me").header("Cookie", deletedCookie).DELETE());
    assertThat(deletion.statusCode()).isEqualTo(204);
    assertThat(guests.existsById(deletedId)).isFalse();
    assertCumulativeIssuedCounts(readPeriod(cutoff, cutoff), currentTotal, previousTotal);

    assertThat(jdbc.update("UPDATE guest SET expires_at = ? WHERE guest_id = ?",
        LocalDateTime.now().minusDays(1), expiredId)).isEqualTo(1);
    assertCumulativeIssuedCounts(readPeriod(cutoff, cutoff), currentTotal, previousTotal);
    expirationScheduler.deleteExpiredGuests();

    assertThat(guests.existsById(expiredId)).isFalse();
    assertCumulativeIssuedCounts(readPeriod(cutoff, cutoff), currentTotal, previousTotal);
  }

  @Test
  @DisplayName("종료일까지 발급 이력이 없으면 두 기간의 누적 발급 수는 0이다")
  void returnsZeroCumulativeIssuanceBeforeAnyRecordedIssuance() throws Exception {
    LocalDate cutoff = LocalDate.of(2023, 6, 1);

    assertCumulativeIssuedCounts(readPeriod(cutoff, cutoff), 0, 0);
  }

  @Test
  @DisplayName("여러 탭을 한 명으로 세고 마지막 탭이 닫히면 실시간 동접에서 제외한다")
  void countsConnectedGuestsAndTracksOpenedRooms() throws Exception {
    var empty = readRealtime();
    assertThat(empty.path("activeGuestCount").asLong()).isZero();
    assertThat(empty.path("openRoomCount").asInt()).isZero();

    String guestCookie = signUp();
    StompSession firstTab = openTab(guestCookie);
    StompSession secondTab = openTab(guestCookie);
    await().atMost(Duration.ofSeconds(5))
        .until(() -> sessionRegistry.activeSessionCount() == 2);
    assertThat(readRealtime().path("activeGuestCount").asLong()).isEqualTo(1);

    joinRoom(secondTab);
    var joined = readRealtime();
    assertThat(joined.path("activeGuestCount").asLong()).isEqualTo(1);
    assertThat(joined.path("openRoomCount").asInt()).isEqualTo(1);

    var left = send(request("/api/v1/rooms/me").header("Cookie", guestCookie).DELETE());
    assertThat(left.statusCode()).isEqualTo(204);
    assertThat(readRealtime().path("openRoomCount").asInt()).isZero();

    firstTab.disconnect();
    await().atMost(Duration.ofSeconds(5)).until(() -> sessionRegistry.activeSessionCount() == 1);
    assertThat(readRealtime().path("activeGuestCount").asLong()).isEqualTo(1);

    secondTab.disconnect();
    await().atMost(Duration.ofSeconds(5)).until(() -> sessionRegistry.activeSessionCount() == 0);
    assertThat(readRealtime().path("activeGuestCount").asLong()).isZero();
  }

  @Test
  @DisplayName("마지막 정상 신호에서 정확히 60초가 지나면 무응답 게스트를 실시간 동접에서 제외한다")
  void excludesSilentGuestAtConnectionTimeout() throws Exception {
    Instant timeoutAt = realtimeClock.instant().plusSeconds(60);
    StompSession tab = openTab(signUp());
    try {
      await().atMost(Duration.ofSeconds(5)).until(() -> sessionRegistry.activeSessionCount() == 1);

      doReturn(timeoutAt.minusMillis(1)).when(realtimeClock).instant();
      assertThat(readRealtime().path("activeGuestCount").asLong()).isEqualTo(1);

      doReturn(timeoutAt).when(realtimeClock).instant();
      assertThat(readRealtime().path("activeGuestCount").asLong()).isZero();
    } finally {
      doReturn(timeoutAt).when(realtimeClock).instant();
      sessionRegistry.expireInactiveSessions();
      if (tab.isConnected()) {
        tab.disconnect();
      }
    }
  }

  @Test
  @DisplayName("HTTP 응답 평균은 완료 시각이 최근 1시간인 요청으로 계산한다")
  void averagesOnlyHttpRequestsCompletedWithinLastHour() throws Exception {
    responseClock.add(Duration.ofHours(1));
    recordHttpResponse(900);

    responseClock.add(Duration.ofHours(1).minusMillis(300));
    recordHttpResponse(60);
    assertThat(responseTimes.averageResponseMs()).isEqualTo(480.0);

    // 첫 응답이 완료된 시각에서 정확히 한 시간이 지나도록 세 번째 요청을 완료한다.
    recordHttpResponse(240);

    var average = readRealtime().path("averageHttpResponseMs");
    assertThat(average.isNumber()).isTrue();
    assertThat(average.asDouble()).isEqualTo(150.0);
  }

  @Test
  @DisplayName("최근 1시간에 완료된 HTTP 요청이 없으면 평균은 null이다")
  void responseAverageIsNullWithoutSamples() throws Exception {
    responseClock.add(Duration.ofHours(1));

    assertThat(readRealtime().path("averageHttpResponseMs").isNull()).isTrue();
  }

  private JsonNode readRealtime() throws Exception {
    var response = send(request(REALTIME_PATH).header("Cookie", adminCookie));
    assertThat(response.statusCode()).isEqualTo(200);
    return objectMapper.readTree(response.body()).path("data");
  }

  private JsonNode readPeriod(LocalDate from, LocalDate to) throws Exception {
    return readPeriod(from, to, "DAY");
  }

  private JsonNode readPeriod(LocalDate from, LocalDate to, String unit) throws Exception {
    var response = send(request(PERIOD_PATH + "?from=" + from + "&to=" + to + "&unit=" + unit)
        .header("Cookie", adminCookie));
    assertThat(response.statusCode()).isEqualTo(200);
    return objectMapper.readTree(response.body()).path("data");
  }

  private void saveDailyIssuance(LocalDate date, long issuedCount) {
    jdbc.update("INSERT INTO daily_guest_issuance (stat_date, issued_count) VALUES (?, ?)",
        date, issuedCount);
  }

  private void saveDailyGuestCounts(LocalDate date, long issuedCount, long revisitCount) {
    saveDailyIssuance(date, issuedCount);
    jdbc.update("INSERT INTO daily_guest_revisit (stat_date, revisit_count) VALUES (?, ?)",
        date, revisitCount);
  }

  private void saveDailyActivity(LocalDate date, long issuedCount, long revisitCount,
      ActivityPeak peak) {
    saveDailyGuestCounts(date, issuedCount, revisitCount);
    jdbc.update("""
        INSERT INTO daily_service_activity_peak
          (stat_date, peak_open_room_count, peak_open_room_at,
           peak_connected_guest_count, peak_connected_guest_at)
        VALUES (?, ?, ?, ?, ?)
        """, date, peak.openRoomCount(), peak.openRoomAt().atOffset(ZoneOffset.UTC),
        peak.connectedGuestCount(), peak.connectedGuestAt().atOffset(ZoneOffset.UTC));
  }

  private void assertDailyActivity(JsonNode day, long issuedCount, long revisitCount,
      ActivityPeak expectedPeak) {
    assertThat(day.path("issuedCount").isIntegralNumber()).isTrue();
    assertThat(day.path("issuedCount").asLong()).isEqualTo(issuedCount);
    assertThat(day.path("revisitCount").isIntegralNumber()).isTrue();
    assertThat(day.path("revisitCount").asLong()).isEqualTo(revisitCount);
    assertActivityPeak(day.path("activityPeak"), expectedPeak);
  }

  private void assertActivityPeak(JsonNode peak, ActivityPeak expectedPeak) {
    assertThat(peak.path("openRoomCount").isIntegralNumber()).isTrue();
    assertThat(peak.path("openRoomCount").asInt()).isEqualTo(expectedPeak.openRoomCount());
    assertThat(Instant.parse(peak.path("openRoomAt").asString())).isEqualTo(expectedPeak.openRoomAt());
    assertThat(peak.path("connectedGuestCount").isIntegralNumber()).isTrue();
    assertThat(peak.path("connectedGuestCount").asLong()).isEqualTo(expectedPeak.connectedGuestCount());
    assertThat(Instant.parse(peak.path("connectedGuestAt").asString()))
        .isEqualTo(expectedPeak.connectedGuestAt());
  }

  private void assertBucketGuestCounts(JsonNode bucket, long issuedCount, double averageRevisitCount) {
    assertThat(bucket.path("issuedCount").isIntegralNumber()).isTrue();
    assertThat(bucket.path("issuedCount").asLong()).isEqualTo(issuedCount);
    assertThat(bucket.path("averageDailyRevisitCount").isNumber()).isTrue();
    assertThat(bucket.path("averageDailyRevisitCount").asDouble()).isEqualTo(averageRevisitCount);
  }

  private void assertMissingBucketMetrics(JsonNode bucket) {
    assertThat(bucket.path("issuedCount").isNull()).isTrue();
    assertThat(bucket.path("averageDailyRevisitCount").isNull()).isTrue();
    assertThat(bucket.path("activityPeak").isNull()).isTrue();
    var focus = bucket.path("focus");
    assertThat(focus.path("averageDailyQualifiedGuestCount").isNull()).isTrue();
    assertThat(focus.path("totalFocusMs").isNull()).isTrue();
    assertThat(focus.path("averageFocusMs").isNull()).isTrue();
    assertThat(focus.path("asOf").isNull()).isTrue();
  }

  private long createFocusGuest() {
    Guest guest = Guest.create(null, null, null);
    guest.assignToken(UUID.randomUUID().toString());
    return guests.saveAndFlush(guest).getGuestId();
  }

  private void saveDailyFocus(long guestId, LocalDate date, long focusMs, Instant savedAt) {
    var timestamp = savedAt.atOffset(ZoneOffset.UTC);
    jdbc.update("""
        INSERT INTO daily_focus (guest_id, focus_date, total_focus_ms, created_at, last_modified_at)
        VALUES (?, ?, ?, ?, ?)
        """, guestId, date, focusMs, timestamp, timestamp);
  }

  private void saveFinalizedFocus(LocalDate date, long qualifiedGuestCount, long totalFocusMs,
      Instant asOf) {
    jdbc.update("""
        INSERT INTO daily_focus_statistics
          (stat_date, qualified_guest_count, total_focus_ms, as_of, finalized_at)
        VALUES (?, ?, ?, ?, ?)
        """, date, qualifiedGuestCount, totalFocusMs, asOf.atOffset(ZoneOffset.UTC),
        atSeoulHour(date.plusDays(1), 0).atOffset(ZoneOffset.UTC));
  }

  private static Instant atSeoulHour(LocalDate date, int hour) {
    return date.atTime(hour, 0).atZone(SEOUL).toInstant();
  }

  private void assertDateRange(JsonNode range, String from, String to, long dayCount) {
    assertThat(range.path("from").asString()).isEqualTo(from);
    assertThat(range.path("to").asString()).isEqualTo(to);
    assertThat(range.path("dayCount").asLong()).isEqualTo(dayCount);
  }

  private void assertCumulativeIssuedCounts(JsonNode data, long current, long previous) {
    var currentCount = data.path("current").path("cumulativeIssuedCount");
    var previousCount = data.path("previous").path("cumulativeIssuedCount");
    assertThat(currentCount.isIntegralNumber()).isTrue();
    assertThat(currentCount.asLong()).isEqualTo(current);
    assertThat(previousCount.isIntegralNumber()).isTrue();
    assertThat(previousCount.asLong()).isEqualTo(previous);
  }

  private void recordHttpResponse(long durationMs) throws Exception {
    var response = send(request(ADMIN_AUTH_PATH + "/me").header("Cookie", adminCookie)
        .header(RESPONSE_DURATION_HEADER, Long.toString(durationMs)));
    assertThat(response.statusCode()).isEqualTo(200);
  }

  private String loginAs(String loginId) throws Exception {
    var csrfResponse = send(request(ADMIN_AUTH_PATH + "/csrf"));
    assertThat(csrfResponse.statusCode()).isEqualTo(200);
    var csrf = objectMapper.readTree(csrfResponse.body()).path("data");
    var body = objectMapper.writeValueAsString(Map.of("loginId", loginId, "password", PASSWORD));
    var response = send(request(ADMIN_AUTH_PATH + "/login")
        .header("Content-Type", "application/json")
        .header("Cookie", cookie(csrfResponse, "ADMIN_SESSION"))
        .header(csrf.path("headerName").asString(), csrf.path("token").asString())
        .POST(HttpRequest.BodyPublishers.ofString(body)));
    assertThat(response.statusCode()).isEqualTo(204);
    return cookie(response, "ADMIN_SESSION");
  }

  private String signUp() throws Exception {
    return signUp(Map.of());
  }

  private String signUp(Map<String, String> profile) throws Exception {
    var response = send(request("/api/v1/guests/signup")
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(profile))));
    assertThat(response.statusCode()).isEqualTo(204);
    return cookie(response, "guestId");
  }

  private long guestIdOf(String nickname) {
    return jdbc.queryForObject("SELECT guest_id FROM guest WHERE nickname = ?", Long.class, nickname);
  }

  private StompSession openTab(String guestCookie) throws Exception {
    WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
    headers.add("Cookie", guestCookie);
    headers.add(TRACK_OBSERVATION_HEADER, "true");
    long completedBefore = httpObservations.completedCount();
    StompSession session = stomp.connectAsync("ws://127.0.0.1:" + port + "/ws-stomp", headers,
            new StompHeaders(), new StompSessionHandlerAdapter() {})
        .get(5, TimeUnit.SECONDS);
    sessions.add(session);
    awaitObservationCompletion(completedBefore);
    return session;
  }

  private void joinRoom(StompSession session) throws Exception {
    CompletableFuture<byte[]> assignment = new CompletableFuture<>();
    session.subscribe("/user/queue/room-assigned", new StompFrameHandler() {
      @Override
      public Type getPayloadType(StompHeaders headers) {
        return byte[].class;
      }

      @Override
      public void handleFrame(StompHeaders headers, Object payload) {
        assignment.complete((byte[]) payload);
      }
    });
    session.send("/app/rooms/join", new byte[0]);
    var result = objectMapper.readTree(assignment.get(5, TimeUnit.SECONDS));
    assertThat(result.path("code").asInt()).isEqualTo(200);
  }

  private HttpRequest.Builder request(String path) {
    return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
        .timeout(Duration.ofSeconds(10));
  }

  private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    long completedBefore = httpObservations.completedCount();
    var response = http.send(request.header(TRACK_OBSERVATION_HEADER, "true").build(),
        HttpResponse.BodyHandlers.ofString());
    awaitObservationCompletion(completedBefore);
    return response;
  }

  private void awaitObservationCompletion(long completedBefore) {
    await().atMost(Duration.ofSeconds(5))
        .until(() -> httpObservations.completedCount() > completedBefore);
  }

  private String cookie(HttpResponse<String> response, String name) {
    return response.headers().allValues("Set-Cookie").stream()
        .filter(header -> header.startsWith(name + "="))
        .findFirst().orElseThrow().split(";", 2)[0];
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class TestClocks {

    @Bean
    @Primary
    Clock realtimeTestClock() {
      return Clock.fixed(Instant.now(), ZoneOffset.UTC);
    }

    @Bean
    MockClock responseClock() {
      return new MockClock();
    }

    @Bean
    @Primary
    SimpleMeterRegistry realtimeTestMeterRegistry(MockClock responseClock) {
      return new SimpleMeterRegistry(SimpleConfig.DEFAULT, responseClock);
    }

    @Bean
    HttpObservationProbe realtimeHttpObservationProbe(MockClock responseClock) {
      return new HttpObservationProbe(responseClock);
    }
  }

  private static final class HttpObservationProbe
      implements ObservationHandler<ServerRequestObservationContext>, Ordered {

    private final MockClock clock;
    private final AtomicLong completed = new AtomicLong();

    private HttpObservationProbe(MockClock clock) {
      this.clock = clock;
    }

    @Override
    public int getOrder() {
      // 관측 종료 콜백은 역순이므로 실제 통계 수집이 끝난 뒤 테스트에 알린다.
      return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public boolean supportsContext(Observation.Context context) {
      return context instanceof ServerRequestObservationContext;
    }

    @Override
    public void onScopeOpened(ServerRequestObservationContext context) {
      // 실제 요청의 관측 시작 이후 지정한 처리시간만큼 테스트 시계를 이동한다.
      String duration = context.getCarrier().getHeader(RESPONSE_DURATION_HEADER);
      if (duration != null) {
        clock.add(Duration.ofMillis(Long.parseLong(duration)));
      }
    }

    @Override
    public void onStop(ServerRequestObservationContext context) {
      if (context.getCarrier().getHeader(TRACK_OBSERVATION_HEADER) != null) {
        completed.incrementAndGet();
      }
    }

    private long completedCount() {
      return completed.get();
    }
  }
}
