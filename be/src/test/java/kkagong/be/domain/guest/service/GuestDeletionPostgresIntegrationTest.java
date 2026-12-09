package kkagong.be.domain.guest.service;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import kkagong.be.domain.guest.repository.GuestRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@DataJpaTest(showSql = false, properties = {
    "spring.flyway.enabled=true",
    "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureTestDatabase(replace = Replace.NONE)
@Import(GuestDeletionService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class GuestDeletionPostgresIntegrationTest {

  private static final String SCHEMA = "guest_deletion_" + UUID.randomUUID().toString().replace("-", "");
  private static final List<String> GUEST_TABLES = List.of(
      "guest", "guest_setting", "guest_sound_setting", "todo", "daily_focus");

  @Autowired
  private GuestDeletionService deletionService;

  @Autowired
  private GuestRepository guestRepository;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", GuestDeletionPostgresIntegrationTest::jdbcUrl);
    registry.add("spring.datasource.username", GuestDeletionPostgresIntegrationTest::username);
    registry.add("spring.datasource.password", GuestDeletionPostgresIntegrationTest::password);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
  }

  @AfterAll
  static void dropTestSchema() {
    JdbcTemplate cleanup = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), username(), password()));
    cleanup.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @ParameterizedTest(name = "자동 만료 삭제 = {0}")
  @ValueSource(booleans = {false, true})
  void deletesGuestAndAllOwnedRows(boolean automatic) {
    LocalDateTime now = LocalDateTime.now();
    long guestId = createGuestWithOwnedRows(automatic ? now.minusDays(1) : now.plusDays(1));
    long otherGuestId = createGuestWithOwnedRows(now.plusDays(1));
    assertGuestRows(guestId, 1);

    boolean deleted = automatic ? deletionService.deleteExpiredGuest(guestId)
        : deletionService.deleteGuest(guestId);

    assertThat(deleted).isTrue();
    assertGuestRows(guestId, 0);
    assertGuestRows(otherGuestId, 1);
  }

  @Test
  @DisplayName("자동 삭제가 행 잠금을 기다리는 동안 재방문이 커밋되면 게스트와 자료를 유지한다")
  void skipsExpiredDeletionWhenRevisitCommitsDuringLockWait() throws Exception {
    LocalDateTime expiredAt = LocalDateTime.now().minusMinutes(2).withNano(0);
    LocalDateTime revisitAt = expiredAt.minusSeconds(1);
    LocalDateTime renewedExpiresAt = revisitAt.plusDays(30);
    long guestId = createGuestWithOwnedRows(expiredAt);
    TransactionTemplate transaction = new TransactionTemplate(transactionManager);

    try (var executor = Executors.newSingleThreadExecutor()) {
      Future<Boolean> deletion = transaction.execute(renewal -> {
        int renewalPid = backendPid();
        // 만료 직전 시작된 정상 재방문의 갱신을 적용하고, 커밋 전까지 행 잠금을 보유한다.
        assertThat(guestRepository.renewGuestExpiration(guestId, revisitAt, renewedExpiresAt))
            .isEqualTo(1);

        CompletableFuture<Integer> deletionPid = new CompletableFuture<>();
        Future<Boolean> pendingDeletion = executor.submit(() -> transaction.execute(removal -> {
          deletionPid.complete(backendPid());
          return deletionService.deleteExpiredGuest(guestId);
        }));

        // PostgreSQL에서 삭제 트랜잭션이 갱신 트랜잭션의 잠금을 실제로 기다리는 것을 확인한다.
        await().alias("게스트 행 잠금 대기").atMost(Duration.ofSeconds(8)).until(() ->
            deletionPid.isDone() && Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT ? = ANY(pg_blocking_pids(?))", Boolean.class, renewalPid, deletionPid.join())));
        return pendingDeletion;
      });

      // 갱신이 커밋되어 잠금이 풀리면 자동 삭제가 연장된 만료 시각을 다시 검사한다.
      assertThat(deletion.get(8, SECONDS)).isFalse();
    }

    assertThat(guestRepository.findById(guestId)).hasValueSatisfying(guest -> {
      assertThat(guest.getLastSeenAt()).isEqualTo(revisitAt);
      assertThat(guest.getExpiresAt()).isEqualTo(renewedExpiresAt);
    });
    assertGuestRows(guestId, 1);
  }

  private long createGuestWithOwnedRows(LocalDateTime expiresAt) {
    OffsetDateTime expiry = expiresAt.atZone(ZoneId.systemDefault()).toOffsetDateTime();
    return new TransactionTemplate(transactionManager).execute(status -> {
      long guestId = jdbcTemplate.queryForObject("""
          INSERT INTO guest (auth_token_hash, nickname, character_type, drink_type, last_seen_at, expires_at)
          VALUES (?, '삭제 테스트', 'Default_Male', 'Americano_ICE', ?, ?)
          RETURNING guest_id
          """, Long.class, UUID.randomUUID().toString(), expiry.minusDays(30), expiry);
      jdbcTemplate.update("INSERT INTO guest_setting (guest_id) VALUES (?)", guestId);
      jdbcTemplate.update("INSERT INTO guest_sound_setting (guest_id, sound_code) VALUES (?, 'KEYBOARD')",
          guestId);
      LocalDate date = expiresAt.toLocalDate();
      jdbcTemplate.update("""
          INSERT INTO todo (guest_id, create_request_id, title, planned_date, sort_order)
          VALUES (?, ?, '삭제 대상 할 일', ?, 1)
          """, guestId, UUID.randomUUID(), date);
      jdbcTemplate.update("""
          INSERT INTO daily_focus (guest_id, focus_date, total_focus_ms)
          VALUES (?, ?, 60000)
          """, guestId, date);
      return guestId;
    });
  }

  private void assertGuestRows(long guestId, long expected) {
    for (String table : GUEST_TABLES) {
      Long count = jdbcTemplate.queryForObject("SELECT count(*) FROM " + table + " WHERE guest_id = ?",
          Long.class, guestId);
      assertThat(count).as("%s의 게스트 행 수", table).isEqualTo(expected);
    }
  }

  private int backendPid() {
    return jdbcTemplate.queryForObject("SELECT pg_backend_pid()", Integer.class);
  }

  private static String jdbcUrl() {
    String url = System.getenv("GUEST_DELETION_POSTGRES_URL");
    return url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  private static String username() {
    return System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  }

  private static String password() {
    return System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  }
}
