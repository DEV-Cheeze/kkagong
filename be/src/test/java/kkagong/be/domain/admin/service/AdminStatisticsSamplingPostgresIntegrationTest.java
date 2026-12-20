package kkagong.be.domain.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doReturn;

import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import kkagong.be.domain.admin.entity.ServiceActivitySample;
import kkagong.be.domain.admin.repository.DailyGuestRevisitRepository;
import kkagong.be.domain.admin.repository.DailyServiceActivityPeakRepository;
import kkagong.be.domain.admin.repository.ServiceActivitySampleRepository;
import kkagong.be.domain.guest.service.SessionTokenGenerator;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import tools.jackson.databind.ObjectMapper;

@EnabledIfEnvironmentVariable(named = "ADMIN_STATISTICS_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "server.address=127.0.0.1",
    "spring.jpa.show-sql=false",
    "kkagong.admin.bootstrap.login-id=",
    "kkagong.admin.bootstrap.password="
})
@AutoConfigureTestDatabase(replace = Replace.NONE)
@ActiveProfiles("postgresql")
@Import(AdminStatisticsSamplingPostgresIntegrationTest.TestClockConfig.class)
class AdminStatisticsSamplingPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("ADMIN_STATISTICS_POSTGRES_URL");
  private static final String POSTGRES_USER =
      System.getenv().getOrDefault("ADMIN_STATISTICS_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD =
      System.getenv().getOrDefault("ADMIN_STATISTICS_POSTGRES_PASSWORD", "");
  private static final String SCHEMA =
      "admin_statistics_" + UUID.randomUUID().toString().replace("-", "");
  private static final ZoneId SEOUL_ZONE = ZoneId.of("Asia/Seoul");

  private final HttpClient http = HttpClient.newHttpClient();
  private final WebSocketStompClient stomp = new WebSocketStompClient(new StandardWebSocketClient());
  private final List<StompSession> tabs = new ArrayList<>();

  @LocalServerPort
  private int port;

  @Autowired
  private AdminStatisticsSamplingScheduler samplingScheduler;

  @Autowired
  private ServiceActivitySampleRepository samples;

  @Autowired
  private DailyServiceActivityPeakRepository peaks;

  @Autowired
  private DailyGuestRevisitRepository revisits;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @Autowired
  private SessionTokenGenerator sessionTokenGenerator;

  @Autowired
  private ObjectMapper objectMapper;

  // 실제 분 경계의 자동 실행을 막고, 테스트에서 수집 시각을 직접 정한다.
  @MockitoBean(name = "adminStatisticsTaskScheduler", enforceOverride = true)
  private TaskScheduler automaticSampling;

  @MockitoSpyBean(name = "samplingTestClock")
  private Clock clock;

  @MockitoSpyBean
  private RoomManager roomManager;

  @MockitoSpyBean
  private GuestStompSessionRegistry sessionRegistry;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> jdbcUrl(SCHEMA));
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
  }

  @BeforeEach
  void prepareSampling() {
    samples.deleteAllInBatch();
    peaks.deleteAllInBatch();
    revisits.deleteAllInBatch();
    stomp.setDefaultHeartbeat(new long[]{0, 0});
  }

  @AfterEach
  void closeClients() {
    tabs.stream().filter(StompSession::isConnected).forEach(StompSession::disconnect);
    stomp.stop();
    http.close();
  }

  @AfterAll
  static void dropTestSchema() {
    dropSchema(SCHEMA);
  }

  private static String jdbcUrl(String schema) {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + schema;
  }

  private static void dropSchema(String schema) {
    var cleanup = new JdbcTemplate(
        new DriverManagerDataSource(POSTGRES_URL, POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
  }

  @Test
  @DisplayName("실제 PostgreSQL에서 Flyway V11이 적용된다")
  void appliesV11() {
    assertThat(jdbc.queryForObject("""
        SELECT success FROM flyway_schema_history WHERE version = '11'
        """, Boolean.class)).isTrue();
  }

  @Test
  @DisplayName("집중시간과 무관하게 고유 게스트를 관측하고 같은 분의 첫 표본을 유지한다")
  void storesUniqueGuestsAndKeepsFirstSampleInSameMinute() throws Exception {
    Instant minute = clock.instant().truncatedTo(ChronoUnit.MINUTES);
    doReturn(minute.plusSeconds(5)).when(clock).instant();

    String firstGuest = signUp();
    String otherGuest = signUp();
    LocalDate date = LocalDate.ofInstant(minute, SEOUL_ZONE);
    new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
      saveFocus(firstGuest, date, 599_999L);
      saveFocus(otherGuest, date, 1_200_000L);
    });

    StompSession firstTab = openTab(firstGuest);
    openTab(firstGuest);
    StompSession otherGuestTab = openTab(otherGuest);
    await().atMost(Duration.ofSeconds(5)).until(() -> sessionRegistry.activeSessionCount() == 3);
    joinRoom(firstTab);

    collectAt(minute.plusSeconds(10));
    assertThat(samples.findAll())
        .extracting(ServiceActivitySample::getSampledAt, ServiceActivitySample::getOpenRoomCount,
            ServiceActivitySample::getConnectedGuestCount)
        .containsExactly(tuple(minute, 1, 2L));
    assertPeak(date, 1, minute, 2, minute);

    // 방 하나와 접속 게스트 한 명이 줄어도 같은 분에 저장된 표본은 유지한다.
    assertThat(send(request("/api/v1/rooms/me").header("Cookie", firstGuest).DELETE()).statusCode())
        .isEqualTo(204);
    otherGuestTab.disconnect();
    await().atMost(Duration.ofSeconds(5)).until(() -> sessionRegistry.activeSessionCount() == 2);
    collectAt(minute.plusSeconds(30));
    assertThat(samples.findAll())
        .extracting(ServiceActivitySample::getSampledAt, ServiceActivitySample::getOpenRoomCount,
            ServiceActivitySample::getConnectedGuestCount)
        .containsExactly(tuple(minute, 1, 2L));

    Instant nextMinute = minute.plus(1, ChronoUnit.MINUTES);
    collectAt(nextMinute);
    assertThat(samples.findAll())
        .extracting(ServiceActivitySample::getSampledAt, ServiceActivitySample::getOpenRoomCount,
            ServiceActivitySample::getConnectedGuestCount)
        .containsExactlyInAnyOrder(tuple(minute, 1, 2L), tuple(nextMinute, 0, 1L));
    assertPeak(date, 1, minute, 2, minute);
  }

  @Test
  @DisplayName("표본은 7일 경계 1ms 전까지 유지되고 정확히 7일에 삭제된다")
  void deletesSamplesAtExactSevenDayCutoff() {
    Instant sampledAt = clock.instant().truncatedTo(ChronoUnit.MINUTES).minus(7, ChronoUnit.DAYS);
    Instant newerSample = sampledAt.plus(1, ChronoUnit.MINUTES);
    collectAt(sampledAt);
    collectAt(newerSample);

    Instant cutoff = sampledAt.plus(7, ChronoUnit.DAYS);
    collectAt(cutoff.minusMillis(1));
    assertThat(samples.existsById(sampledAt)).isTrue();
    assertThat(samples.existsById(newerSample)).isTrue();

    collectAt(cutoff);
    assertThat(samples.existsById(sampledAt)).isFalse();
    assertThat(samples.existsById(newerSample)).isTrue();
    assertThat(samples.existsById(cutoff)).isTrue();
  }

  @Test
  @DisplayName("V13은 기존 표본을 서울 날짜로 나누고 지표별 최고값의 최초 관측 시각을 채운다")
  void backfillsDailyPeaksWhenUpgradingFromV12() {
    String backfillSchema = SCHEMA + "_backfill";
    var dataSource = new DriverManagerDataSource(
        jdbcUrl(backfillSchema) + "&options=-c%20TimeZone%3DUTC", POSTGRES_USER, POSTGRES_PASSWORD);
    var backfillJdbc = new JdbcTemplate(dataSource);
    var migrations = Flyway.configure().dataSource(dataSource).schemas(backfillSchema);
    LocalDate date = LocalDate.of(2026, 12, 15);
    Instant midnight = date.atStartOfDay(SEOUL_ZONE).toInstant();
    Instant roomPeakAt = midnight.minus(2, ChronoUnit.MINUTES);
    Instant guestPeakAt = midnight.minus(1, ChronoUnit.MINUTES);

    try {
      // V12까지 적용하고 표본을 넣은 뒤, V13의 초기 집계만 따로 검증한다.
      migrations.target("12").load().migrate();
      backfillJdbc.update("""
          INSERT INTO service_activity_sample (sampled_at, open_room_count, connected_guest_count)
          VALUES (?, 5, 21), (?, 5, 20), (?, 0, 0)
          """, guestPeakAt.atOffset(ZoneOffset.UTC), roomPeakAt.atOffset(ZoneOffset.UTC),
          midnight.atOffset(ZoneOffset.UTC));

      migrations.target("13").load().migrate();
      assertThat(backfillJdbc.queryForObject("""
          SELECT success FROM flyway_schema_history WHERE version = '13'
          """, Boolean.class)).isTrue();
      assertThat(backfillJdbc.query("""
          SELECT stat_date, peak_open_room_count, peak_open_room_at,
                 peak_connected_guest_count, peak_connected_guest_at
          FROM daily_service_activity_peak ORDER BY stat_date
          """, (row, index) -> tuple(row.getObject("stat_date", LocalDate.class),
          row.getInt("peak_open_room_count"),
          row.getObject("peak_open_room_at", OffsetDateTime.class).toInstant(),
          row.getLong("peak_connected_guest_count"),
          row.getObject("peak_connected_guest_at", OffsetDateTime.class).toInstant())))
          .containsExactly(tuple(date.minusDays(1), 5, roomPeakAt, 21L, guestPeakAt),
              tuple(date, 0, midnight, 0L, midnight));
    } finally {
      dropSchema(backfillSchema);
    }
  }

  @Test
  @DisplayName("방과 동접 최고값을 각각 갱신하고 동률과 같은 분 재실행에는 최초 표본을 유지한다")
  void updatesPeaksIndependentlyAndKeepsFirstObservations() {
    LocalDate date = LocalDate.ofInstant(clock.instant(), SEOUL_ZONE);
    Instant firstSample = date.atStartOfDay(SEOUL_ZONE).toInstant();
    collectAt(firstSample, 4, 20);
    assertPeak(date, 4, firstSample, 20, firstSample);

    // 같은 분에 관측값이 더 커져도 저장된 표본과 최고값을 유지한다.
    collectAt(firstSample.plusSeconds(30), 8, 40);
    assertThat(samples.findAll()).singleElement().satisfies(sample -> {
      assertThat(sample.getSampledAt()).isEqualTo(firstSample);
      assertThat(sample.getOpenRoomCount()).isEqualTo(4);
      assertThat(sample.getConnectedGuestCount()).isEqualTo(20);
    });
    assertPeak(date, 4, firstSample, 20, firstSample);

    Instant roomPeakAt = firstSample.plus(1, ChronoUnit.MINUTES);
    collectAt(roomPeakAt, 5, 18);
    assertPeak(date, 5, roomPeakAt, 20, firstSample);

    Instant guestPeakAt = firstSample.plus(2, ChronoUnit.MINUTES);
    collectAt(guestPeakAt, 3, 22);
    assertPeak(date, 5, roomPeakAt, 22, guestPeakAt);

    collectAt(firstSample.plus(3, ChronoUnit.MINUTES), 5, 22);
    assertPeak(date, 5, roomPeakAt, 22, guestPeakAt);
  }

  @Test
  @DisplayName("서울 자정부터 새 날짜에 집계하고 최고값과 재방문은 정확히 90일에 정리한다")
  void splitsDaysAtSeoulMidnightAndDeletesDailyStatisticsAtNinetyDays() {
    LocalDate date = LocalDate.ofInstant(clock.instant(), SEOUL_ZONE).minusDays(90);
    LocalDate nextDate = date.plusDays(1);
    Instant midnight = nextDate.atStartOfDay(SEOUL_ZONE).toInstant();
    Instant previousSample = midnight.minus(1, ChronoUnit.MINUTES);
    collectAt(midnight.minusMillis(1), 7, 30);
    collectAt(midnight, 2, 4);
    revisits.increment(date);
    revisits.increment(nextDate);

    assertPeak(date, 7, previousSample, 30, previousSample);
    assertPeak(nextDate, 2, midnight, 4, midnight);

    Instant cutoff = date.plusDays(90).atStartOfDay(SEOUL_ZONE).toInstant();
    collectAt(cutoff.minusMillis(1), 0, 0);
    // 분 표본은 7일이 지나 정리됐어도 일별 최고값은 90일 경계 직전까지 남는다.
    assertThat(samples.existsById(previousSample)).isFalse();
    samplingScheduler.deleteExpiredDailyStatistics();
    assertPeak(date, 7, previousSample, 30, previousSample);
    assertThat(revisits.existsById(date)).isTrue();

    doReturn(cutoff).when(clock).instant();
    samplingScheduler.deleteExpiredDailyStatistics();
    assertThat(peaks.existsById(date)).isFalse();
    assertThat(revisits.existsById(date)).isFalse();
    assertPeak(nextDate, 2, midnight, 4, midnight);
    assertThat(revisits.existsById(nextDate)).isTrue();
  }

  private void saveFocus(String guestCookie, LocalDate date, long focusMs) {
    String tokenHash = sessionTokenGenerator.hashForLookup(guestCookie.substring("guestId=".length()));
    assertThat(jdbc.update("""
        INSERT INTO daily_focus (guest_id, focus_date, total_focus_ms)
        SELECT guest_id, ?, ? FROM guest_session WHERE token_hash = ?
        """, date, focusMs, tokenHash)).isEqualTo(1);
  }

  private void assertPeak(LocalDate date, int rooms, Instant roomAt, long guests, Instant guestAt) {
    assertThat(peaks.findById(date)).hasValueSatisfying(peak -> {
      assertThat(peak.getPeakOpenRoomCount()).isEqualTo(rooms);
      assertThat(peak.getPeakOpenRoomAt()).isEqualTo(roomAt);
      assertThat(peak.getPeakConnectedGuestCount()).isEqualTo(guests);
      assertThat(peak.getPeakConnectedGuestAt()).isEqualTo(guestAt);
    });
  }

  private void collectAt(Instant now, int openRoomCount, long connectedGuestCount) {
    doReturn(openRoomCount).when(roomManager).activeRoomCount();
    doReturn(connectedGuestCount).when(sessionRegistry).connectedGuestCount(now);
    collectAt(now);
  }

  private void collectAt(Instant now) {
    doReturn(now).when(clock).instant();
    samplingScheduler.collectSample();
  }

  private String signUp() throws Exception {
    var response = send(request("/api/v1/guests/signup")
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString("{}")));
    assertThat(response.statusCode()).isEqualTo(204);
    return response.headers().allValues("Set-Cookie").stream()
        .filter(header -> header.startsWith("guestId="))
        .findFirst().orElseThrow().split(";", 2)[0];
  }

  private StompSession openTab(String guestCookie) throws Exception {
    var headers = new WebSocketHttpHeaders();
    headers.add("Cookie", guestCookie);
    StompSession tab = stomp.connectAsync("ws://127.0.0.1:" + port + "/ws-stomp", headers,
            new StompHeaders(), new StompSessionHandlerAdapter() {})
        .get(5, TimeUnit.SECONDS);
    tabs.add(tab);
    return tab;
  }

  private void joinRoom(StompSession tab) throws Exception {
    CompletableFuture<byte[]> assignment = new CompletableFuture<>();
    tab.subscribe("/user/queue/room-assigned", new StompFrameHandler() {
      @Override
      public Type getPayloadType(StompHeaders headers) {
        return byte[].class;
      }

      @Override
      public void handleFrame(StompHeaders headers, Object payload) {
        assignment.complete((byte[]) payload);
      }
    });
    tab.send("/app/rooms/join", new byte[0]);
    var response = objectMapper.readTree(assignment.get(5, TimeUnit.SECONDS));
    assertThat(response.path("code").asInt()).isEqualTo(200);
  }

  private HttpRequest.Builder request(String path) {
    return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
        .timeout(Duration.ofSeconds(10));
  }

  private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class TestClockConfig {

    @Bean
    @Primary
    Clock samplingTestClock() {
      return Clock.fixed(Instant.now(), ZoneOffset.UTC);
    }
  }
}
