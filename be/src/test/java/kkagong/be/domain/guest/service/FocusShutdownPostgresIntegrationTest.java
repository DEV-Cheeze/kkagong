package kkagong.be.domain.guest.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.micrometer.core.instrument.MeterRegistry;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import kkagong.be.BeApplication;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.guest.repository.GuestSettingRepository;
import kkagong.be.domain.room.dto.response.RoomMembershipResponse;
import kkagong.be.domain.room.service.RoomService;
import kkagong.be.domain.timer.entity.TimerDurations;
import kkagong.be.domain.timer.entity.TimerSettings;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.entity.TimerState.Phase;
import kkagong.be.domain.timer.entity.TimerState.Status;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.domain.timer.service.TaskService;
import kkagong.be.domain.timer.service.TimerService;
import kkagong.be.domain.todo.dto.request.TodoCreateRequest;
import kkagong.be.domain.todo.service.TodoCommandService;
import kkagong.be.domain.todo.service.TodoQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@EnabledIfEnvironmentVariable(named = "FOCUS_SHUTDOWN_POSTGRES_URL", matches = ".+")
class FocusShutdownPostgresIntegrationTest {

  private static final Instant STARTED_AT = Instant.parse("2026-12-02T00:00:00Z");
  private static final Instant SHUTDOWN_AT = STARTED_AT.plusSeconds(80);
  private static final LocalDate FOCUS_DATE = LocalDate.of(2026, 12, 2);
  private static final TimerSettings SAVED_SETTINGS = new TimerSettings(40, 7, 20, true);
  private static final String SAVED_TODO_TITLE = "재시작 뒤 복원할 할 일";
  private static final String POSTGRES_URL = System.getenv("FOCUS_SHUTDOWN_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv("FOCUS_SHUTDOWN_POSTGRES_USER");
  private static final String POSTGRES_PASSWORD = System.getenv("FOCUS_SHUTDOWN_POSTGRES_PASSWORD");

  @Test
  @DisplayName("Spring 컨텍스트 정상 종료 시 미정산 20초까지 PostgreSQL에 저장한다")
  void normalShutdownPersistsFinalSettlement() {
    try (var database = new TestDatabase(newSchema())) {
      Long guestId;
      try (var context = database.startApplication()) {
        guestId = createGuest(context);
        startFocusAndSettleFirstMinute(context, guestId);
        assertThat(context.getBean(InMemoryVisitStore.class)
            .findDailyFocusByKey(new DailyFocusId(guestId, FOCUS_DATE))).isEqualTo(60_000L);
        assertThat(database.jdbc.queryForObject("SELECT count(*) FROM daily_focus", Long.class))
            .isZero();
        var registry = context.getBean(MeterRegistry.class);
        assertThat(registry.get("focus.persistence.pending.keys").gauge().value()).isEqualTo(1.0);
        assertThat(registry.get("focus.persistence.pending.oldest.age").timeGauge()
            .value(TimeUnit.MILLISECONDS)).isGreaterThanOrEqualTo(0.0);
      }

      // 종료된 컨텍스트와 별도인 JDBC 연결에서 커밋된 누적값을 확인한다.
      assertThat(database.readDailyTotal(guestId, FOCUS_DATE)).isEqualTo(80_000L);
    }
  }

  @Test
  @DisplayName("첫 청크 롤백 이후 성공한 청크를 유지하고 실패 키만 최신값으로 재시도한다")
  void isolatedChunkRollbackRetriesOnlyFailedKeys() {
    try (var database = new TestDatabase(newSchema());
         var context = database.startApplication()) {
      Long guestId = createGuest(context);
      var timerStore = context.getBean(InMemoryTimerStore.class);
      var visitStore = context.getBean(InMemoryVisitStore.class);
      var scheduler = context.getBean(FocusSettlementScheduler.class);
      timerStore.readLocked(guestId, ignored -> {
        for (int day = 0; day <= 100; day++) {
          visitStore.addSettledFocus(guestId, Map.of(FOCUS_DATE.minusDays(day), 60_000L));
        }
        return null;
      });
      database.failFirstWriteChunk();

      scheduler.persistPendingFocus();

      var successDates = database.jdbc.queryForList(
          "SELECT focus_date FROM daily_focus", LocalDate.class);
      assertThat(successDates).hasSize(1);
      LocalDate successDate = successDates.getFirst();
      var successId = new DailyFocusId(guestId, successDate);
      var failedIds = visitStore.findAllRetryIds();
      assertThat(failedIds).hasSize(100).doesNotContain(successId);
      assertThat(visitStore.pendingWritesGuestIds()).containsExactlyInAnyOrderElementsOf(failedIds);
      assertThat(database.readDailyTotal(guestId, successDate)).isEqualTo(60_000L);

      LocalDate failedDate = failedIds.iterator().next().getFocusDate();
      timerStore.readLocked(guestId, ignored -> {
        visitStore.addSettledFocus(guestId, Map.of(successDate, 15_000L, failedDate, 10_000L));
        return null;
      });
      context.getBean(TestClock.class).set(SHUTDOWN_AT.plusSeconds(60));

      scheduler.retryPendingFocus();

      assertThat(database.jdbc.queryForObject("SELECT count(*) FROM daily_focus", Long.class))
          .isEqualTo(101L);
      assertThat(database.readDailyTotal(guestId, failedDate)).isEqualTo(70_000L);
      assertThat(database.readDailyTotal(guestId, successDate)).isEqualTo(60_000L);
      assertThat(visitStore.pendingWritesGuestIds()).containsExactly(successId);
      assertThat(visitStore.findAllRetryIds()).isEmpty();
    }
  }

  @Test
  @DisplayName("집중 종료 중 PostgreSQL 연결이 끊겨도 복구 후 25분을 한 번만 반영한다")
  void recoversTimerAndFocusSummaryAfterPostgresDisconnectAtDeadline() throws Exception {
    try (var interruptedDatabase = new InterruptiblePostgresDatabase();
         var database = new TestDatabase(newSchema(), interruptedDatabase.jdbcUrl);
         var context = database.startApplication("--spring.datasource.hikari.connection-timeout=1000",
             "--spring.datasource.hikari.validation-timeout=500");
         var client = HttpClient.newHttpClient()) {
      var clock = context.getBean(TestClock.class);
      clock.set(STARTED_AT);
      context.getBean("taskScheduler", ThreadPoolTaskScheduler.class).setClock(clock);
      String token = context.getBean(GuestService.class)
          .guestSignUp(new GuestSignUpRequest("DB 복구 테스트", null, null));
      Long guestId = context.getBean(AuthService.class).validateToken(token);
      context.getBean(GuestSettingService.class).updateTimerSettings(guestId, 25, 5, 15, true);
      int port = context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
      var json = context.getBean(ObjectMapper.class);

      HttpRequest start = guestRequest(port, "/api/v1/timer/actions", token)
          .header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString("""
              {"action":"START"}
              """))
          .build();
      assertThat(client.send(start, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(200);
      var timerStore = context.getBean(InMemoryTimerStore.class);
      TimerState focus = timerStore.find(guestId).orElseThrow();
      assertThat(focus.status()).isEqualTo(Status.RUNNING);
      assertThat(focus.phase()).isEqualTo(Phase.FOCUS);
      assertThat(focus.endsAt()).isEqualTo(STARTED_AT.plus(Duration.ofMinutes(25)));
      HttpRequest timerRequest = guestRequest(port, "/api/v1/timer", token).GET().build();

      clock.set(focus.endsAt().minusSeconds(1));
      try {
        interruptedDatabase.disconnect();
        assertThat(client.send(timerRequest, HttpResponse.BodyHandlers.discarding()).statusCode())
            .isEqualTo(500);

        // 종료 예약과 같은 작업을 예정 종료 시각에 실행해 설정 조회 실패를 재현한다.
        clock.set(focus.endsAt());
        assertThatThrownBy(() -> context.getBean(TaskService.class)
            .finishIfDue(guestId, focus.intervalId(), focus.endsAt()))
            .hasRootCauseInstanceOf(SQLException.class);
      } finally {
        clock.set(focus.endsAt().plusSeconds(1));
        interruptedDatabase.reconnect();
      }

      JsonNode recovered = readData(client, timerRequest, json);
      assertThat(recovered.path("phase").asString()).isEqualTo("SHORT_BREAK");
      assertThat(recovered.path("status").asString()).isEqualTo("RUNNING");
      assertThat(recovered.path("intervalId").asString()).isNotEqualTo(focus.intervalId().toString());
      assertThat(Instant.parse(recovered.path("endsAt").asString()))
          .isEqualTo(focus.endsAt().plus(Duration.ofMinutes(5)));

      long expectedFocusMs = Duration.ofMinutes(25).toMillis();
      HttpRequest summaryRequest = guestRequest(port, "/api/v1/guests/me/focus-summary", token).GET().build();
      for (int secondsAfterEnd = 1; secondsAfterEnd <= 3; secondsAfterEnd++) {
        clock.set(focus.endsAt().plusSeconds(secondsAfterEnd));
        JsonNode summary = readData(client, summaryRequest, json);
        assertThat(summary.path("todayFocusMs").asLong()).isEqualTo(expectedFocusMs);
        assertThat(summary.path("visitFocusMs").asLong()).isEqualTo(expectedFocusMs);
      }
      context.getBean(FocusSettlementScheduler.class).persistPendingFocus();
      assertThat(database.readDailyTotal(guestId, FOCUS_DATE)).isEqualTo(expectedFocusMs);
    }
  }

  @Test
  @DisplayName("WAS 재시작 후 커밋된 집중 누적·할 일·설정을 복원하고 좌석·방문·타이머를 초기화한다")
  void forcedExitRestoresOnlyCommittedPersonalData(
      @TempDir(cleanup = CleanupMode.ON_SUCCESS) Path files) throws Exception {
    try (var database = new TestDatabase(newSchema())) {
      Path readyFile = files.resolve("ready");
      Path childLog = files.resolve("application.log");
      String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
      Process worker = new ProcessBuilder(java, "-cp", writeClasspathJar(files).toString(),
          CrashFixture.class.getName(), database.schema, readyFile.toString())
          .redirectErrorStream(true)
          .redirectOutput(childLog.toFile())
          .start();

      Long guestId;
      try {
        await().alias("강제 종료 테스트 JVM 준비. 로그 " + childLog)
            .atMost(Duration.ofSeconds(45))
            .until(() -> Files.exists(readyFile) || !worker.isAlive());
        assertThat(readyFile).as("별도 JVM 준비 완료. 로그 %s", childLog).exists();
        assertThat(worker.isAlive()).isTrue();
        guestId = database.jdbc.queryForObject("SELECT guest_id FROM guest", Long.class);
        assertThat(database.readDailyTotal(guestId, FOCUS_DATE)).isEqualTo(60_000L);
      } finally {
        worker.destroyForcibly();
        assertThat(worker.waitFor(10, TimeUnit.SECONDS)).isTrue();
      }

      // 정상 종료 훅이 실행됐다면 DB에 80초가 저장됐을 시점이다.
      assertThat(database.readDailyTotal(guestId, FOCUS_DATE)).isEqualTo(60_000L);
      try (var restarted = database.startApplication()) {
        var summary = restarted.getBean(FocusSummaryService.class).getSummary(guestId);
        assertThat(summary.todayFocusMs()).isEqualTo(60_000L);
        assertThat(summary.visitFocusMs()).isZero();
        assertThat(restarted.getBean(InMemoryTimerStore.class).find(guestId)).isEmpty();
        assertThat(restarted.getBean(InMemoryVisitStore.class).findVisitStartedAt(guestId)).isNull();
        assertThat(restarted.getBean(RoomService.class).getMembership(guestId))
            .isEqualTo(RoomMembershipResponse.solo());

        var settings = restarted.getBean(GuestSettingRepository.class).findTimerSettings(guestId);
        assertThat(settings).contains(SAVED_SETTINGS);
        var timer = restarted.getBean(TimerService.class).getTimerInfo(guestId);
        assertThat(timer.status()).isEqualTo(Status.READY);
        assertThat(timer.phase()).isEqualTo(Phase.FOCUS);
        assertThat(timer.durationMs()).isEqualTo(Duration.ofMinutes(SAVED_SETTINGS.focusMinutes()).toMillis());
        assertThat(timer.intervalId()).isNull();

        var todos = restarted.getBean(TodoQueryService.class).getTodos(guestId, FOCUS_DATE);
        assertThat(todos.currentTodo()).isNotNull();
        assertThat(todos.currentTodo().title()).isEqualTo(SAVED_TODO_TITLE);
        assertThat(todos.todos()).isEmpty();
      }
    }
  }

  private static Path writeClasspathJar(Path files) throws IOException {
    // Gradle 테스트 클래스 로더의 긴 클래스패스를 Windows 명령행에 직접 넘기지 않는다.
    Set<String> classpath = new LinkedHashSet<>();
    for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
      if (!entry.isBlank()) {
        classpath.add(Path.of(entry).toUri().toASCIIString());
      }
    }
    for (ClassLoader loader = FocusShutdownPostgresIntegrationTest.class.getClassLoader();
         loader != null; loader = loader.getParent()) {
      if (loader instanceof URLClassLoader urls) {
        for (URL url : urls.getURLs()) {
          classpath.add(url.toExternalForm());
        }
      }
    }
    assertThat(classpath).isNotEmpty();
    var manifest = new Manifest();
    manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, String.join(" ", classpath));
    Path jar = files.resolve("classpath.jar");
    try (var out = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
      out.finish();
    }
    return jar;
  }

  private static String newSchema() {
    return "focus_shutdown_" + UUID.randomUUID().toString().replace("-", "");
  }

  private static Long createGuest(ConfigurableApplicationContext context) {
    Guest guest = Guest.create(null, "종료 테스트", null);
    guest.assignToken("a".repeat(64));
    return context.getBean(GuestRepository.class).saveAndFlush(guest).getGuestId();
  }

  private static HttpRequest.Builder guestRequest(int port, String path, String token) {
    return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
        .timeout(Duration.ofSeconds(5))
        .header("Cookie", "guestId=" + token);
  }

  private static JsonNode readData(HttpClient client, HttpRequest request, ObjectMapper json)
      throws IOException, InterruptedException {
    HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).as("GET %s", request.uri().getPath()).isEqualTo(200);
    return json.readTree(response.body()).path("data");
  }

  private static void startFocusAndSettleFirstMinute(
      ConfigurableApplicationContext context, Long guestId) {
    TimerDurations durations = new TimerDurations(25, 5, 15);
    TimerState ready = new TimerState(null, Phase.FOCUS, Status.READY,
        durations.durationMs(Phase.FOCUS), null, null, null, durations, 0);
    context.getBean(InMemoryTimerStore.class)
        .update(guestId, ignored -> ready.start(UUID.randomUUID(), STARTED_AT));
    context.getBean(FocusSettlementService.class).settle(guestId, STARTED_AT.plusSeconds(60));
  }

  public static class CrashFixture {

    public static void main(String[] args) throws Exception {
      var context = new TestDatabase(args[0]).startApplication();
      var clock = context.getBean(TestClock.class);
      clock.set(STARTED_AT);
      String token = context.getBean(GuestService.class)
          .guestSignUp(new GuestSignUpRequest("재시작 테스트", null, null));
      Long guestId = context.getBean(AuthService.class).validateToken(token);
      context.getBean(GuestSettingService.class).updateTimerSettings(guestId,
          SAVED_SETTINGS.focusMinutes(), SAVED_SETTINGS.shortBreakMinutes(),
          SAVED_SETTINGS.longBreakMinutes(), SAVED_SETTINGS.autoTransition());

      var todoCommands = context.getBean(TodoCommandService.class);
      var todo = todoCommands.createTodo(guestId,
          new TodoCreateRequest(UUID.randomUUID(), SAVED_TODO_TITLE, FOCUS_DATE, null, null));
      todoCommands.selectCurrentTodo(guestId, todo.todoId());
      var roomService = context.getBean(RoomService.class);
      roomService.joinRoom(guestId);
      assertThat(roomService.getMembership(guestId).mode()).isEqualTo(RoomMembershipResponse.Mode.SHARED);

      clock.set(SHUTDOWN_AT);
      startFocusAndSettleFirstMinute(context, guestId);
      context.getBean(FocusSettlementScheduler.class).persistPendingFocus();
      context.getBean(FocusSettlementService.class).settle(guestId, SHUTDOWN_AT);
      var summary = context.getBean(FocusSummaryService.class).getSummary(guestId);
      assertThat(summary.todayFocusMs()).isEqualTo(80_000L);
      assertThat(summary.visitFocusMs()).isEqualTo(80_000L);
      Files.createFile(Path.of(args[1]));
      new CountDownLatch(1).await();
    }
  }

  private static final class InterruptiblePostgresDatabase implements AutoCloseable {

    private final String name = "focus_recovery_" + UUID.randomUUID().toString().replace("-", "");
    private final JdbcTemplate maintenance = new JdbcTemplate(
        new DriverManagerDataSource(POSTGRES_URL, POSTGRES_USER, POSTGRES_PASSWORD));
    private final String jdbcUrl;

    InterruptiblePostgresDatabase() {
      URI base = URI.create(POSTGRES_URL.substring("jdbc:".length()));
      jdbcUrl = "jdbc:postgresql://" + base.getRawAuthority() + "/" + name
          + (base.getRawQuery() == null ? "" : "?" + base.getRawQuery());
      maintenance.execute("CREATE DATABASE " + name);
    }

    void disconnect() {
      // 전용 DB의 신규 연결을 막고 애플리케이션 풀이 열어 둔 실제 연결을 종료한다.
      maintenance.execute("ALTER DATABASE " + name + " ALLOW_CONNECTIONS false");
      assertThat(maintenance.queryForList("""
          SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = ?
          """, Boolean.class, name)).isNotEmpty().containsOnly(true);
      await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
          assertThat(maintenance.queryForObject(
              "SELECT count(*) FROM pg_stat_activity WHERE datname = ?", Long.class, name)).isZero());
    }

    void reconnect() {
      maintenance.execute("ALTER DATABASE " + name + " ALLOW_CONNECTIONS true");
    }

    @Override
    public void close() {
      maintenance.execute("DROP DATABASE " + name + " WITH (FORCE)");
    }
  }

  private static final class TestDatabase implements AutoCloseable {

    private final String schema;
    private final String jdbcUrl;
    private final JdbcTemplate jdbc;

    TestDatabase(String schema) {
      this(schema, POSTGRES_URL);
    }

    TestDatabase(String schema, String baseUrl) {
      this.schema = schema;
      jdbcUrl = baseUrl + (baseUrl.contains("?") ? "&" : "?") + "currentSchema=" + schema;
      jdbc = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl, POSTGRES_USER, POSTGRES_PASSWORD));
    }

    ConfigurableApplicationContext startApplication(String... extraArguments) {
      var arguments = new ArrayList<>(List.of("--server.address=127.0.0.1", "--server.port=0",
          "--spring.datasource.url=" + jdbcUrl,
          "--spring.datasource.username=" + POSTGRES_USER,
          "--spring.datasource.password=" + POSTGRES_PASSWORD,
          "--spring.flyway.enabled=true", "--spring.flyway.schemas=" + schema,
          "--spring.jpa.hibernate.ddl-auto=validate", "--spring.jpa.show-sql=false"));
      arguments.addAll(List.of(extraArguments));
      return new SpringApplicationBuilder(BeApplication.class, TestClockConfig.class)
          .run(arguments.toArray(String[]::new));
    }

    long readDailyTotal(Long guestId, LocalDate date) {
      return jdbc.queryForObject(
          "SELECT total_focus_ms FROM daily_focus WHERE guest_id = ? AND focus_date = ?",
          Long.class, guestId, date);
    }

    void failFirstWriteChunk() {
      jdbc.execute("CREATE SEQUENCE test_chunk_writes");
      // 행을 쓴 뒤 실패시켜 청크 전체를 롤백한다. 시퀀스 증가는 롤백과 별개다.
      jdbc.execute("""
          CREATE FUNCTION fail_first_chunk() RETURNS trigger LANGUAGE plpgsql AS $$
          BEGIN
            IF nextval('test_chunk_writes') = 1 THEN
              RAISE EXCEPTION 'test chunk rollback' USING ERRCODE = '40001';
            END IF;
            RETURN NULL;
          END;
          $$
          """);
      jdbc.execute("""
          CREATE TRIGGER fail_first_chunk AFTER INSERT ON daily_focus
          FOR EACH STATEMENT EXECUTE FUNCTION fail_first_chunk()
          """);
    }

    @Override
    public void close() {
      jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
    }
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class TestClockConfig {

    @Bean
    @Primary
    TestClock shutdownTestClock() {
      return new TestClock(new AtomicReference<>(SHUTDOWN_AT), ZoneOffset.UTC);
    }
  }

  private static final class TestClock extends Clock {

    private final AtomicReference<Instant> time;
    private final ZoneId zone;

    TestClock(AtomicReference<Instant> time, ZoneId zone) {
      this.time = time;
      this.zone = zone;
    }

    void set(Instant at) {
      time.set(at);
    }

    @Override
    public Instant instant() {
      return time.get();
    }

    @Override
    public ZoneId getZone() {
      return zone;
    }

    @Override
    public Clock withZone(ZoneId newZone) {
      return new TestClock(time, newZone);
    }
  }
}
