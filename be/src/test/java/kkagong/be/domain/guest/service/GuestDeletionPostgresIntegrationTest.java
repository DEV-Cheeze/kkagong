package kkagong.be.domain.guest.service;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import kkagong.be.domain.guest.dto.DailyFocusSaveSnapshot;
import kkagong.be.domain.guest.dto.FocusQueryJson;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.repository.GuestRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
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
@Import({GuestDeletionService.class, GuestExpirationScheduler.class, ChunkWriter.class})
@ImportAutoConfiguration(JacksonAutoConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class GuestDeletionPostgresIntegrationTest {

  private static final String SCHEMA = "guest_deletion_" + UUID.randomUUID().toString().replace("-", "");
  private static final String IPV4_ADDRESS = "192.0.2.17";
  private static final List<String> GUEST_TABLES = List.of(
      "guest", "guest_setting", "guest_sound_setting", "todo", "daily_focus", "guest_last_access_ip");

  @Autowired
  private GuestDeletionService deletionService;

  @Autowired
  private GuestExpirationScheduler expirationScheduler;

  @Autowired
  private ChunkWriter chunkWriter;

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
    dropSchema(SCHEMA);
  }

  @BeforeEach
  void clearGuests() {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(status -> jdbcTemplate.update("DELETE FROM guest"));
  }

  @Test
  @DisplayName("V16의 게스트와 설정을 유지하며 V17 접속 IP 테이블을 적용한다")
  void upgradesFromV16AndPreservesGuestData() {
    String upgradeSchema = SCHEMA + "_v16";
    var dataSource = new DriverManagerDataSource(jdbcUrl(upgradeSchema), username(), password());
    var database = new JdbcTemplate(dataSource);
    var migration = Flyway.configure().dataSource(dataSource).schemas(upgradeSchema);
    OffsetDateTime expiresAt = OffsetDateTime.now().plusDays(30).withNano(0);

    try {
      migration.target("16").load().migrate();
      long guestId = insertGuest(database, expiresAt);
      database.update("INSERT INTO guest_setting (guest_id, focus_minutes) VALUES (?, 45)", guestId);
      var guestBefore = database.queryForMap("SELECT * FROM guest WHERE guest_id = ?", guestId);
      var settingsBefore = database.queryForMap("SELECT * FROM guest_setting WHERE guest_id = ?", guestId);

      migration.target("17").load().migrate();

      assertThat(database.queryForObject("""
          SELECT success FROM flyway_schema_history WHERE version = '17'
          """, Boolean.class)).isTrue();
      assertThat(database.queryForMap("SELECT * FROM guest WHERE guest_id = ?", guestId))
          .isEqualTo(guestBefore);
      assertThat(database.queryForMap("SELECT * FROM guest_setting WHERE guest_id = ?", guestId))
          .isEqualTo(settingsBefore);
      assertThat(database.queryForObject("SELECT count(*) FROM guest_last_access_ip", Long.class))
          .isZero();
    } finally {
      dropSchema(upgradeSchema);
    }
  }

  @Test
  @DisplayName("게스트당 IP 한 행을 유지하며 IPv4를 IPv6로 바꿀 수 있다")
  void storesIpv4AndIpv6WithOneRowPerGuest() {
    LocalDateTime expiresAt = LocalDateTime.now().plusDays(30).withNano(0);
    long guestId = createGuestWithOwnedRows(expiresAt);
    OffsetDateTime collectedAt = expiresAt.atZone(ZoneId.systemDefault()).toOffsetDateTime()
        .minusDays(30);
    String ipv6Address = "2001:db8::17";
    OffsetDateTime refreshedAt = collectedAt.plusSeconds(1);
    var transaction = new TransactionTemplate(transactionManager);

    // 기존 IP가 있는 게스트에 별도 행을 추가하면 기본 키 제약에 걸린다.
    assertThatThrownBy(() -> transaction.executeWithoutResult(ignored ->
        insertGuestIp(guestId, ipv6Address, refreshedAt))).isInstanceOf(DuplicateKeyException.class);
    assertGuestIp(guestId, IPV4_ADDRESS, 4, collectedAt);

    transaction.executeWithoutResult(ignored -> assertThat(jdbcTemplate.update("""
        UPDATE guest_last_access_ip
        SET ip_address = CAST(? AS inet), collected_at = ?
        WHERE guest_id = ?
        """, ipv6Address, refreshedAt, guestId)).isEqualTo(1));
    assertGuestIp(guestId, ipv6Address, 6, refreshedAt);
  }

  @ParameterizedTest(name = "{0} (/{2})")
  @CsvSource({"192.0.2.17, 4, 32", "2001:db8::17, 6, 128"})
  @DisplayName("V20은 단일 IPv4·IPv6 주소에 3일 차단 규칙을 저장한다")
  void storesSingleAddressBlockForThreeDays(String address, int family, int maskLength) {
    OffsetDateTime startedAt = OffsetDateTime.parse("2026-06-01T00:00:00Z");
    OffsetDateTime expiresAt = startedAt.plusDays(3);
    var transaction = new TransactionTemplate(transactionManager);
    long blockId = transaction.execute(status -> insertIpBlock(address, startedAt, expiresAt));

    assertThat(jdbcTemplate.query("""
        SELECT host(ip_address), family(ip_address), masklen(ip_address), started_at, expires_at
        FROM ip_block WHERE id = ?
        """, (row, index) -> tuple(row.getString(1), row.getInt(2), row.getInt(3),
        row.getObject(4, OffsetDateTime.class).toInstant(),
        row.getObject(5, OffsetDateTime.class).toInstant()), blockId))
        .containsExactly(tuple(address, family, maskLength, startedAt.toInstant(), expiresAt.toInstant()));
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {"192.0.2.0/24", "2001:db8::/48"})
  @DisplayName("IPv4·IPv6 대역의 차단을 거부한다")
  void rejectsNetworkBlock(String network) {
    OffsetDateTime startedAt = OffsetDateTime.parse("2026-06-01T00:00:00Z");
    var transaction = new TransactionTemplate(transactionManager);

    assertThatThrownBy(() -> transaction.execute(status -> insertIpBlock(network, startedAt, startedAt.plusHours(1))))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ip_block_single_address");
  }

  @ParameterizedTest(name = "만료 시각 {0}")
  @ValueSource(strings = {"2026-06-01T00:00:00Z", "2026-05-31T23:59:59Z", "infinity"})
  @DisplayName("V20은 시작 이후의 유한한 만료 시각만 허용한다")
  void rejectsInvalidIpBlockExpiration(String expiresAt) {
    OffsetDateTime startedAt = OffsetDateTime.parse("2026-06-01T00:00:00Z");
    var transaction = new TransactionTemplate(transactionManager);

    assertThatThrownBy(() -> transaction.executeWithoutResult(status -> jdbcTemplate.update("""
        INSERT INTO ip_block (ip_address, started_at, expires_at)
        VALUES (CAST(? AS inet), ?, CAST(? AS timestamptz))
        """, IPV4_ADDRESS, startedAt, expiresAt)))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ip_block_duration");
  }

  @Test
  @DisplayName("게스트를 삭제해도 같은 IP의 차단 규칙과 차단·수동 해제 감사 이력이 유지된다")
  void preservesIpBlocksAndAuditsAfterGuestDeletion() {
    long guestId = createGuestWithOwnedRows(LocalDateTime.now().plusDays(30).withNano(0));
    assertGuestRows(guestId, 1);
    OffsetDateTime now = OffsetDateTime.now().withNano(0);
    OffsetDateTime previousStartedAt = now.minusMinutes(30);
    OffsetDateTime previousExpiresAt = previousStartedAt.plusHours(1);
    OffsetDateTime releasedAt = now.minusMinutes(10);
    var transaction = new TransactionTemplate(transactionManager);

    long releasedBlockId = transaction.execute(status -> {
      long blockId = insertIpBlock(IPV4_ADDRESS, previousStartedAt, previousExpiresAt);
      insertBlockAudit(blockId, previousStartedAt, previousExpiresAt);
      assertThat(jdbcTemplate.update("UPDATE ip_block SET released_at = ? WHERE id = ?",
          releasedAt, blockId)).isEqualTo(1);
      jdbcTemplate.update("""
          INSERT INTO ip_block_audit (ip_block_id, actor_operator_id, actor_role, action,
              previous_blocked, new_blocked, previous_expires_at, new_expires_at, reason, created_at)
          VALUES (?, 1, 'ADMIN', 'RELEASE', TRUE, FALSE, ?, ?, '제한 해제', ?)
          """, blockId, previousExpiresAt, previousExpiresAt, releasedAt);
      return blockId;
    });

    OffsetDateTime expiresAt = now.plusHours(1);
    long activeBlockId = transaction.execute(status -> {
      long blockId = insertIpBlock(IPV4_ADDRESS, now, expiresAt);
      insertBlockAudit(blockId, now, expiresAt);
      return blockId;
    });
    String blocksQuery = "SELECT * FROM ip_block WHERE id IN (?, ?) ORDER BY id";
    String auditsQuery = "SELECT * FROM ip_block_audit WHERE ip_block_id IN (?, ?) ORDER BY id";
    var blocksBefore = jdbcTemplate.queryForList(blocksQuery, releasedBlockId, activeBlockId);
    var auditsBefore = jdbcTemplate.queryForList(auditsQuery, releasedBlockId, activeBlockId);
    assertThat(blocksBefore).hasSize(2);
    assertThat(auditsBefore).extracting(row -> row.get("action")).containsExactly("BLOCK", "RELEASE", "BLOCK");

    assertThat(deletionService.deleteGuest(guestId)).isTrue();

    assertGuestRows(guestId, 0);
    assertThat(jdbcTemplate.queryForList(blocksQuery, releasedBlockId, activeBlockId)).isEqualTo(blocksBefore);
    assertThat(jdbcTemplate.queryForList(auditsQuery, releasedBlockId, activeBlockId)).isEqualTo(auditsBefore);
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

  @ParameterizedTest(name = "스케줄러에서 자동 삭제 = {0}")
  @ValueSource(booleans = {false, true})
  @DisplayName("자동 삭제가 행 잠금을 기다리는 동안 재방문이 커밋되면 게스트와 자료를 유지한다")
  void skipsExpiredDeletionWhenRevisitCommitsDuringLockWait(boolean scheduled) throws Exception {
    LocalDateTime expiredAt = LocalDateTime.now().minusMinutes(2).withNano(0);
    LocalDateTime revisitAt = expiredAt.minusSeconds(1);
    LocalDateTime renewedExpiresAt = revisitAt.plusDays(30);
    long guestId = createGuestWithOwnedRows(expiredAt);
    TransactionTemplate transaction = new TransactionTemplate(transactionManager);

    try (var executor = Executors.newSingleThreadExecutor()) {
      Future<?> deletion = transaction.execute(renewal -> {
        int renewalPid = backendPid();
        // 만료 직전 시작된 정상 재방문의 갱신을 적용하고, 커밋 전까지 행 잠금을 보유한다.
        assertThat(guestRepository.renewGuestExpiration(guestId, revisitAt, renewedExpiresAt))
            .isEqualTo(1);

        Future<?> pendingDeletion = executor.submit(() -> {
          if (scheduled) {
            expirationScheduler.deleteExpiredGuests();
          } else {
            assertThat(deletionService.deleteExpiredGuest(guestId)).isFalse();
          }
        });

        // 삭제가 행 잠금을 기다릴 때까지 갱신 커밋을 보류한다. 스케줄러는 그 전에 후보를 읽는다.
        await().alias("게스트 행 잠금 대기").atMost(Duration.ofSeconds(8)).until(() ->
            Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                SELECT EXISTS (
                  SELECT 1 FROM pg_locks WHERE NOT granted AND ? = ANY(pg_blocking_pids(pid))
                )
                """, Boolean.class, renewalPid)));
        return pendingDeletion;
      });

      // 갱신이 커밋되어 잠금이 풀리면 자동 삭제가 연장된 만료 시각을 다시 검사한다.
      deletion.get(8, SECONDS);
    }

    assertThat(guestRepository.findById(guestId)).hasValueSatisfying(guest -> {
      assertThat(guest.getLastSeenAt()).isEqualTo(revisitAt);
      assertThat(guest.getExpiresAt()).isEqualTo(renewedExpiresAt);
    });
    assertGuestRows(guestId, 1);
  }

  @Test
  @DisplayName("만료 스케줄러는 만료된 게스트와 그 소유 자료만 삭제한다")
  void schedulerDeletesOnlyExpiredGuests() {
    LocalDateTime now = LocalDateTime.now();
    long expiredGuestId = createGuestWithOwnedRows(now.minusDays(1));
    long activeGuestId = createGuestWithOwnedRows(now.plusDays(1));

    expirationScheduler.deleteExpiredGuests();

    assertGuestRows(expiredGuestId, 0);
    assertGuestRows(activeGuestId, 1);
  }

  @Test
  @DisplayName("유효한 게스트의 30일 넘은 할 일과 집중 기록은 만료 배치 후에도 유지된다")
  void schedulerPreservesOldRecordsForActiveGuest() {
    LocalDateTime now = LocalDateTime.now().withNano(0);
    OffsetDateTime recordedAt = now.minusDays(45).atZone(ZoneId.systemDefault()).toOffsetDateTime();
    LocalDate recordDate = recordedAt.toLocalDate();
    long expiredGuestId = createGuestWithOwnedRows(now.minusDays(1));
    long activeGuestId = createGuestWithOwnedRows(now.plusDays(29));

    // 최근 방문으로 여전히 유효한 게스트에게 45일 전에 생성된 기록을 준비한다.
    long todoId = new TransactionTemplate(transactionManager).execute(status -> {
      jdbcTemplate.update("UPDATE guest SET created_at = ? WHERE guest_id = ?",
          recordedAt.minusDays(1), activeGuestId);
      long oldTodoId = jdbcTemplate.queryForObject("""
          UPDATE todo SET planned_date = ?, completed_at = ?, created_at = ?, last_modified_at = ?
          WHERE guest_id = ?
          RETURNING id
          """, Long.class, recordDate, recordedAt, recordedAt, recordedAt, activeGuestId);
      assertThat(jdbcTemplate.update("""
          UPDATE daily_focus SET focus_date = ?, created_at = ?, last_modified_at = ?
          WHERE guest_id = ?
          """, recordDate, recordedAt, recordedAt, activeGuestId)).isEqualTo(1);
      return oldTodoId;
    });

    expirationScheduler.deleteExpiredGuests();

    assertGuestRows(expiredGuestId, 0);
    assertGuestRows(activeGuestId, 1);
    assertThat(jdbcTemplate.queryForObject("""
        SELECT id FROM todo
        WHERE guest_id = ? AND planned_date = ? AND completed_at = ? AND created_at = ?
        """, Long.class, activeGuestId, recordDate, recordedAt, recordedAt)).isEqualTo(todoId);
    assertThat(jdbcTemplate.queryForObject("""
        SELECT total_focus_ms FROM daily_focus WHERE guest_id = ? AND focus_date = ? AND created_at = ?
        """, Long.class, activeGuestId, recordDate, recordedAt)).isEqualTo(60_000L);
  }

  @Test
  @DisplayName("만료 삭제 전의 집중시간 스냅샷을 저장해도 유효한 게스트만 반영한다")
  void skipsExpiredGuestWhenSavingStaleFocusChunk() {
    LocalDateTime now = LocalDateTime.now();
    LocalDateTime expiredAt = now.minusDays(1);
    LocalDateTime activeExpiresAt = now.plusDays(1);
    long expiredGuestId = createGuestWithOwnedRows(expiredAt);
    long activeGuestId = createGuestWithOwnedRows(activeExpiresAt);

    // 저장 배치가 두 게스트의 스냅샷을 확보한 뒤 만료 삭제가 먼저 커밋된 상황을 만든다.
    LocalDate expiredDate = expiredAt.toLocalDate();
    var staleSnapshot = new DailyFocusSaveSnapshot(new DailyFocusId(expiredGuestId, expiredDate),
        new FocusQueryJson(expiredGuestId, expiredDate, 90_000L), 30_000L);
    LocalDate activeDate = activeExpiresAt.toLocalDate();
    var activeSnapshot = new DailyFocusSaveSnapshot(new DailyFocusId(activeGuestId, activeDate),
        new FocusQueryJson(activeGuestId, activeDate, 105_000L), 45_000L);

    expirationScheduler.deleteExpiredGuests();
    assertGuestRows(expiredGuestId, 0);

    assertThat(chunkWriter.saveChunk(List.of(staleSnapshot, activeSnapshot)))
        .hasValue(List.of(activeSnapshot));

    assertGuestRows(expiredGuestId, 0);
    assertGuestRows(activeGuestId, 1);
    assertThat(jdbcTemplate.queryForObject("""
        SELECT total_focus_ms FROM daily_focus WHERE guest_id = ? AND focus_date = ?
        """, Long.class, activeGuestId, activeDate)).isEqualTo(105_000L);
  }

  @Test
  @DisplayName("만료 대상이 201건이어도 여러 묶음을 읽어 모두 삭제한다")
  void schedulerDeletesExpiredGuestsAcrossBatches() {
    LocalDateTime expiredAt = LocalDateTime.now().minusDays(1);
    for (int guest = 0; guest < 201; guest++) {
      createGuestWithOwnedRows(expiredAt);
    }

    expirationScheduler.deleteExpiredGuests();

    for (String table : GUEST_TABLES) {
      assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Long.class))
          .as("%s에 남은 행 수", table).isZero();
    }
  }

  @Test
  @DisplayName("한 게스트의 커밋이 실패해도 나머지를 삭제하고 다음 실행에서 실패한 게스트를 다시 처리한다")
  void schedulerContinuesAfterOneGuestDeletionFails() {
    LocalDateTime expiredAt = LocalDateTime.now().minusDays(1);
    long firstGuestId = createGuestWithOwnedRows(expiredAt);
    long blockedGuestId = createGuestWithOwnedRows(expiredAt);
    long lastGuestId = createGuestWithOwnedRows(expiredAt);

    TransactionTemplate transaction = new TransactionTemplate(transactionManager);
    transaction.executeWithoutResult(status -> {
      // 지정한 게스트만 FK 검사가 커밋 시점에 실패하도록 지연 제약을 준비한다.
      jdbcTemplate.execute("""
          CREATE TABLE guest_deletion_guard (
            guest_id BIGINT PRIMARY KEY REFERENCES guest (guest_id) DEFERRABLE INITIALLY DEFERRED
          )
          """);
      jdbcTemplate.update("INSERT INTO guest_deletion_guard (guest_id) VALUES (?)", blockedGuestId);
    });

    try {
      expirationScheduler.deleteExpiredGuests();

      assertGuestRows(firstGuestId, 0);
      assertGuestRows(blockedGuestId, 1);
      assertGuestRows(lastGuestId, 0);
    } finally {
      transaction.executeWithoutResult(status -> jdbcTemplate.execute("DROP TABLE guest_deletion_guard"));
    }

    expirationScheduler.deleteExpiredGuests();

    assertGuestRows(blockedGuestId, 0);
  }

  private long createGuestWithOwnedRows(LocalDateTime expiresAt) {
    OffsetDateTime expiry = expiresAt.atZone(ZoneId.systemDefault()).toOffsetDateTime();
    return new TransactionTemplate(transactionManager).execute(status -> {
      long guestId = insertGuest(jdbcTemplate, expiry);
      insertGuestIp(guestId, IPV4_ADDRESS, expiry.minusDays(30));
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

  private static long insertGuest(JdbcTemplate database, OffsetDateTime expiry) {
    return database.queryForObject("""
        INSERT INTO guest (auth_token_hash, nickname, character_type, drink_type, last_seen_at, expires_at)
        VALUES (?, '삭제 테스트', 'Default_Male', 'Americano_ICE', ?, ?)
        RETURNING guest_id
        """, Long.class, UUID.randomUUID().toString(), expiry.minusDays(30), expiry);
  }

  private void insertGuestIp(long guestId, String address, OffsetDateTime collectedAt) {
    jdbcTemplate.update("""
        INSERT INTO guest_last_access_ip (guest_id, ip_address, collected_at)
        VALUES (?, CAST(? AS inet), ?)
        """, guestId, address, collectedAt);
  }

  private long insertIpBlock(String address, OffsetDateTime startedAt, OffsetDateTime expiresAt) {
    return jdbcTemplate.queryForObject("""
        INSERT INTO ip_block (ip_address, started_at, expires_at)
        VALUES (CAST(? AS inet), ?, ?)
        RETURNING id
        """, Long.class, address, startedAt, expiresAt);
  }

  private void insertBlockAudit(long blockId, OffsetDateTime startedAt, OffsetDateTime expiresAt) {
    jdbcTemplate.update("""
        INSERT INTO ip_block_audit (ip_block_id, actor_operator_id, actor_role, action,
            previous_blocked, new_blocked, previous_expires_at, new_expires_at, reason, created_at)
        VALUES (?, 1, 'ADMIN', 'BLOCK', FALSE, TRUE, NULL, ?, '반복 악용 확인', ?)
        """, blockId, expiresAt, startedAt);
  }

  private void assertGuestIp(long guestId, String address, int family, OffsetDateTime collectedAt) {
    assertThat(jdbcTemplate.query("""
        SELECT host(ip_address), family(ip_address), collected_at
        FROM guest_last_access_ip WHERE guest_id = ?
        """, (row, index) -> tuple(row.getString(1), row.getInt(2),
        row.getObject(3, OffsetDateTime.class).toInstant()), guestId))
        .containsExactly(tuple(address, family, collectedAt.toInstant()));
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
    return jdbcUrl(SCHEMA);
  }

  private static String jdbcUrl(String schema) {
    String url = System.getenv("GUEST_DELETION_POSTGRES_URL");
    return url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema;
  }

  private static void dropSchema(String schema) {
    JdbcTemplate cleanup = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(schema), username(), password()));
    cleanup.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
  }

  private static String username() {
    return System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  }

  private static String password() {
    return System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  }
}
