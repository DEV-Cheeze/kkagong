package kkagong.be.domain.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import kkagong.be.BeApplication;
import kkagong.be.support.TestJvmClasspath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;

@EnabledIfEnvironmentVariable(named = "ADMIN_BOOTSTRAP_POSTGRES_URL", matches = "jdbc:postgresql:.+")
class InitialAdminPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("ADMIN_BOOTSTRAP_POSTGRES_URL");
  private static final String POSTGRES_USER =
      System.getenv().getOrDefault("ADMIN_BOOTSTRAP_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD =
      System.getenv().getOrDefault("ADMIN_BOOTSTRAP_POSTGRES_PASSWORD", "");
  private static final String FIRST_LOGIN = "first-admin";
  private static final String FIRST_PASSWORD = "first-admin-test-password";
  private static final String SECOND_LOGIN = "second-admin";
  private static final String SECOND_PASSWORD = "second-admin-test-password";

  @Test
  @DisplayName("V8 적용 뒤 최초 관리자 비밀번호를 해시로 저장하고 재기동해도 기존 계정을 유지한다")
  void startupAppliesV8AndRestartKeepsTheFirstAdmin() {
    try (var database = new TestDatabase()) {
      SavedAccount firstAccount;
      OffsetDateTime registeredAt;
      try (var context = database.startApplication(FIRST_LOGIN, FIRST_PASSWORD)) {
        assertThat(database.jdbc.queryForObject("""
            SELECT success FROM flyway_schema_history WHERE version = '8'
            """, Boolean.class)).isTrue();

        var accounts = database.readAccounts();
        assertThat(accounts).hasSize(1);
        firstAccount = accounts.getFirst();
        assertThat(firstAccount.loginId()).isEqualTo(FIRST_LOGIN);
        assertThat(firstAccount.role()).isEqualTo("ADMIN");
        assertThat(firstAccount.passwordHash()).isNotEqualTo(FIRST_PASSWORD);
        assertThat(context.getBean(PasswordEncoder.class)
            .matches(FIRST_PASSWORD, firstAccount.passwordHash())).isTrue();
        registeredAt = database.readRegisteredAt();
        assertThat(registeredAt).isNotNull();
      }

      // 다른 배포 설정으로 다시 기동해도 처음 저장한 계정과 등록 시각을 유지한다.
      database.startAndCloseApplication(SECOND_LOGIN, SECOND_PASSWORD);
      assertThat(database.readAccounts()).containsExactly(firstAccount);
      assertThat(database.readRegisteredAt()).isEqualTo(registeredAt);
    }
  }

  @Test
  @DisplayName("두 애플리케이션이 최초 등록을 동시에 시도해도 한 명만 저장한다")
  void concurrentStartupRegistersOnlyOneAdmin(
      @TempDir(cleanup = CleanupMode.ON_SUCCESS) Path files) throws Exception {
    try (var database = new TestDatabase()) {
      database.startAndCloseApplication("", "");
      assertThat(database.readAccounts()).isEmpty();
      assertThat(database.readRegisteredAt()).isNull();

      Path classpath = TestJvmClasspath.writeJar(files.resolve("classpath.jar"), getClass());
      // 같은 초기화 행을 잠가 별도 서버 프로세스 두 개가 모두 등록 쿼리까지 도달하게 한다.
      try (var connection = database.dataSource.getConnection()) {
        connection.setAutoCommit(false);
        try (var statement = connection.createStatement();
             var row = statement.executeQuery("""
                 SELECT id FROM operator_account_bootstrap WHERE id = 1 FOR UPDATE
                 """)) {
          assertThat(row.next()).isTrue();
        }

        try (var first = database.startProcess(classpath, files.resolve("first.log"),
                 FIRST_LOGIN, FIRST_PASSWORD);
             var second = database.startProcess(classpath, files.resolve("second.log"),
                 SECOND_LOGIN, SECOND_PASSWORD)) {
          try {
            await().alias("두 서버의 등록 쿼리 대기. 로그 " + files)
                .atMost(Duration.ofSeconds(60)).until(() ->
                    !first.process().isAlive() || !second.process().isAlive()
                        || database.countWaitingRegistrations() == 2L);
            assertThat(first.process().isAlive()).as("첫 서버 로그 %s", first.log()).isTrue();
            assertThat(second.process().isAlive()).as("두 번째 서버 로그 %s", second.log()).isTrue();
            assertThat(database.countWaitingRegistrations()).isEqualTo(2L);
          } finally {
            connection.rollback();
          }

          first.awaitSuccessfulExit();
          second.awaitSuccessfulExit();
        }
      }

      assertThat(database.readAccounts()).singleElement().satisfies(account -> {
        assertThat(account.loginId()).isIn(FIRST_LOGIN, SECOND_LOGIN);
        assertThat(account.role()).isEqualTo("ADMIN");
      });
      assertThat(database.readRegisteredAt()).isNotNull();
    }
  }

  @Test
  @DisplayName("관리자 INSERT가 실패하면 등록 이력도 롤백되어 같은 설정으로 재시도할 수 있다")
  void failedInsertRollsBackRegistrationForTheNextStartup() {
    try (var database = new TestDatabase()) {
      database.startAndCloseApplication("", "");
      // 실제 PostgreSQL 제약으로 계정 저장 단계만 실패시킨다.
      database.jdbc.execute("""
          ALTER TABLE operator_account
          ADD CONSTRAINT test_reject_admin_insert CHECK (role <> 'ADMIN')
          """);

      assertThatThrownBy(() -> database.startAndCloseApplication(FIRST_LOGIN, FIRST_PASSWORD))
          .rootCause()
          .isInstanceOfSatisfying(SQLException.class, error -> {
            assertThat(error.getSQLState()).isEqualTo("23514");
            assertThat(error.getMessage()).contains("test_reject_admin_insert");
          });
      assertThat(database.readAccounts()).isEmpty();
      assertThat(database.readRegisteredAt()).isNull();

      database.jdbc.execute("""
          ALTER TABLE operator_account DROP CONSTRAINT test_reject_admin_insert
          """);
      database.startAndCloseApplication(FIRST_LOGIN, FIRST_PASSWORD);

      assertThat(database.readAccounts()).singleElement().satisfies(account -> {
        assertThat(account.loginId()).isEqualTo(FIRST_LOGIN);
        assertThat(account.role()).isEqualTo("ADMIN");
      });
      assertThat(database.readRegisteredAt()).isNotNull();
    }
  }

  private record SavedAccount(long id, String loginId, String passwordHash, String role) {
  }

  private record BootstrapProcess(Process process, Path log) implements AutoCloseable {

    void awaitSuccessfulExit() throws InterruptedException {
      assertThat(process.waitFor(30, TimeUnit.SECONDS)).as("서버 종료. 로그 %s", log).isTrue();
      assertThat(process.exitValue()).as("서버 종료 코드. 로그 %s", log).isZero();
    }

    @Override
    public void close() throws InterruptedException {
      if (process.isAlive()) {
        process.destroyForcibly();
        assertThat(process.waitFor(10, TimeUnit.SECONDS)).as("테스트 서버 정리. 로그 %s", log).isTrue();
      }
    }
  }

  public static final class BootstrapWorker {

    public static void main(String[] args) {
      var database = new TestDatabase(args[0]);
      database.applicationBuilder().run(database.startupArguments()).close();
    }
  }

  private static final class TestDatabase implements AutoCloseable {

    private final String schema;
    private final String jdbcUrl;
    private final DriverManagerDataSource dataSource;
    private final JdbcTemplate jdbc;

    TestDatabase() {
      this("admin_bootstrap_" + UUID.randomUUID().toString().replace("-", ""));
    }

    TestDatabase(String schema) {
      this.schema = schema;
      jdbcUrl = POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?")
          + "currentSchema=" + schema + "&ApplicationName=" + schema;
      dataSource = new DriverManagerDataSource(jdbcUrl, POSTGRES_USER, POSTGRES_PASSWORD);
      jdbc = new JdbcTemplate(dataSource);
    }

    ConfigurableApplicationContext startApplication(String loginId, String password) {
      return applicationBuilder()
          .initializers(context -> context.getEnvironment().getPropertySources().addFirst(
              new MapPropertySource("testDeployment", Map.of(
                  "KKAGONG_ADMIN_BOOTSTRAP_LOGIN_ID", loginId,
                  "KKAGONG_ADMIN_BOOTSTRAP_PASSWORD", password))))
          .run(startupArguments());
    }

    void startAndCloseApplication(String loginId, String password) {
      try (var context = startApplication(loginId, password)) {
        assertThat(context.isActive()).isTrue();
      }
    }

    BootstrapProcess startProcess(Path classpath, Path log, String loginId, String password)
        throws IOException {
      String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
      var launcher = new ProcessBuilder(java, "-cp", classpath.toString(),
          BootstrapWorker.class.getName(), schema)
          .redirectErrorStream(true)
          .redirectOutput(log.toFile());
      launcher.environment().put("KKAGONG_ADMIN_BOOTSTRAP_LOGIN_ID", loginId);
      launcher.environment().put("KKAGONG_ADMIN_BOOTSTRAP_PASSWORD", password);
      return new BootstrapProcess(launcher.start(), log);
    }

    private SpringApplicationBuilder applicationBuilder() {
      return new SpringApplicationBuilder(BeApplication.class).profiles("postgresql");
    }

    private String[] startupArguments() {
      return new String[]{"--server.address=127.0.0.1", "--server.port=0",
          "--spring.datasource.url=" + jdbcUrl,
          "--spring.datasource.username=" + POSTGRES_USER,
          "--spring.datasource.password=" + POSTGRES_PASSWORD,
          "--spring.flyway.schemas=" + schema, "--spring.jpa.show-sql=false"};
    }

    List<SavedAccount> readAccounts() {
      return jdbc.query("""
          SELECT id, login_id, password_hash, role FROM operator_account
          """, (row, index) -> new SavedAccount(row.getLong("id"), row.getString("login_id"),
          row.getString("password_hash"), row.getString("role")));
    }

    OffsetDateTime readRegisteredAt() {
      return jdbc.queryForObject("""
          SELECT registered_at FROM operator_account_bootstrap WHERE id = 1
          """, OffsetDateTime.class);
    }

    long countWaitingRegistrations() {
      return jdbc.queryForObject("""
          SELECT count(*) FROM pg_stat_activity
          WHERE application_name = ? AND wait_event_type = 'Lock'
            AND query LIKE '%UPDATE operator_account_bootstrap%'
          """, Long.class, schema);
    }

    @Override
    public void close() {
      jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
    }
  }
}
