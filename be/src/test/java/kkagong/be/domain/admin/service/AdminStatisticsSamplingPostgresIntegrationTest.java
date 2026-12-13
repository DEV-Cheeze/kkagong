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
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import kkagong.be.domain.admin.entity.ServiceActivitySample;
import kkagong.be.domain.admin.repository.ServiceActivitySampleRepository;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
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
  private GuestStompSessionRegistry sessionRegistry;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private ObjectMapper objectMapper;

  // 실제 분 경계의 자동 실행을 막고, 테스트에서 수집 시각을 직접 정한다.
  @MockitoBean(name = "adminStatisticsTaskScheduler", enforceOverride = true)
  private TaskScheduler automaticSampling;

  @MockitoSpyBean(name = "samplingTestClock")
  private Clock clock;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> POSTGRES_URL
        + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
  }

  @BeforeEach
  void prepareSampling() {
    samples.deleteAllInBatch();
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
    var cleanup = new JdbcTemplate(
        new DriverManagerDataSource(POSTGRES_URL, POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  @DisplayName("실제 PostgreSQL에서 Flyway V11이 적용된다")
  void appliesV11() {
    assertThat(jdbc.queryForObject("""
        SELECT success FROM flyway_schema_history WHERE version = '11'
        """, Boolean.class)).isTrue();
  }

  @Test
  @DisplayName("열린 방과 고유 접속 게스트를 분당 한 행에 저장하고 같은 분의 첫 표본을 유지한다")
  void storesUniqueGuestsAndKeepsFirstSampleInSameMinute() throws Exception {
    Instant minute = clock.instant().truncatedTo(ChronoUnit.MINUTES);
    doReturn(minute.plusSeconds(5)).when(clock).instant();

    String firstGuest = signUp();
    StompSession firstTab = openTab(firstGuest);
    openTab(firstGuest);
    StompSession otherGuestTab = openTab(signUp());
    await().atMost(Duration.ofSeconds(5)).until(() -> sessionRegistry.activeSessionCount() == 3);
    joinRoom(firstTab);

    collectAt(minute.plusSeconds(10));
    assertThat(samples.findAll())
        .extracting(ServiceActivitySample::getSampledAt, ServiceActivitySample::getOpenRoomCount,
            ServiceActivitySample::getConnectedGuestCount)
        .containsExactly(tuple(minute, 1, 2L));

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
