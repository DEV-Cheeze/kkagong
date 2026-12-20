package kkagong.be.domain.guest.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.callback.BaseCallback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GuestOAuthPostgresIntegrationTest {

  private final String schema = "guest_oauth_" + UUID.randomUUID().toString().replace("-", "");
  private JdbcTemplate jdbc;
  private long existingGuestId;
  private Map<String, Object> existingGuest;

  @BeforeAll
  void migrateFromV36() {
    var source = postgresDataSource(schema);
    jdbc = new JdbcTemplate(source);
    var migration = Flyway.configure().dataSource(source).schemas(schema);
    migration.target("36").load().migrate();
    existingGuestId = insertGuest("기존 게스트");
    existingGuest = readGuest(existingGuestId);
    migration.target("37").load().migrate();
    migration.target("38").callbacks(new BaseCallback() {
      @Override
      public boolean supports(Event event, Context context) {
        return event == Event.BEFORE_EACH_MIGRATE;
      }

      @Override
      public void handle(Event event, Context context) {
        // V38과 같은 트랜잭션의 CURRENT_TIMESTAMP를 사용해 정확한 만료 경계를 만든다.
        var migrationJdbc = new JdbcTemplate(new SingleConnectionDataSource(context.getConnection(), true));
        migrationJdbc.update("""
            INSERT INTO guest (auth_token_hash, nickname, character_type, drink_type, last_seen_at, expires_at)
            SELECT token_hash, '만료 경계 게스트', 'Default_Male', 'Americano_ICE',
                CURRENT_TIMESTAMP - INTERVAL '1 day', CURRENT_TIMESTAMP + expiry_offset
            FROM (VALUES
                ('legacy-still-valid', INTERVAL '1 microsecond'),
                ('legacy-exact-expiry', INTERVAL '0 microseconds'),
                ('legacy-already-expired', INTERVAL '-1 microsecond')
            ) AS fixtures(token_hash, expiry_offset)
            """);
      }
    }).load().migrate();
  }

  @AfterAll
  void dropSchema() {
    if (jdbc != null) {
      jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
    }
  }

  @Test
  void preservesGuestCreatedBeforeMigration() {
    assertThat(readGuest(existingGuestId)).isEqualTo(existingGuest);
  }

  @Test
  void copiesLegacyHashAndExpirationWithoutChangingThem() {
    var session = jdbc.queryForMap("""
        SELECT token_hash, expires_at, revoked_at FROM guest_session WHERE guest_id = ?
        """, existingGuestId);

    assertThat(session).containsEntry("token_hash", existingGuest.get("auth_token_hash"))
        .containsEntry("expires_at", existingGuest.get("expires_at"))
        .containsEntry("revoked_at", null);
  }

  @Test
  void backfillsOnlyTokensStrictlyBeforeExpiration() {
    assertThat(jdbc.queryForList("""
        SELECT token_hash FROM guest_session
        WHERE token_hash IN ('legacy-still-valid', 'legacy-exact-expiry', 'legacy-already-expired')
        """, String.class)).containsExactly("legacy-still-valid");
  }

  @Test
  void reconcilesOnlyActiveLegacyTokensAfterV38() {
    String upgradeSchema = schema + "_v39";
    var source = postgresDataSource(upgradeSchema);
    var upgradeJdbc = new JdbcTemplate(source);
    var migration = Flyway.configure().dataSource(source).schemas(upgradeSchema);
    var before = new HashMap<String, Map<String, Object>>();

    try {
      // V38 적용을 마친 뒤에도 구버전 WAS가 가입·재방문한 상태를 재현한다.
      migration.target("38").load().migrate();
      var result = migration.target("39").callbacks(new BaseCallback() {
        @Override
        public boolean supports(Event event, Context context) {
          return event == Event.BEFORE_EACH_MIGRATE;
        }

        @Override
        public void handle(Event event, Context context) {
          // V39와 같은 트랜잭션의 CURRENT_TIMESTAMP를 기준으로 만료 직전과 만료 경계를 만든다.
          var migrationJdbc = new JdbcTemplate(new SingleConnectionDataSource(context.getConnection(), true));
          insertReconciliationFixtures(migrationJdbc);
          for (var session : migrationJdbc.queryForList("SELECT * FROM guest_session")) {
            before.put((String) session.get("token_hash"), session);
          }
        }
      }).load().migrate();

      assertThat(result.migrationsExecuted).isEqualTo(1);
      // 누락된 유효 토큰은 추가하고, 기한이 바뀐 유효 세션은 같은 행에서 만료 시각만 조정한다.
      var created = sessionRow(upgradeJdbc, "missing-valid");
      assertThat(created).containsEntry("guest_id", upgradeJdbc.queryForObject(
          "SELECT guest_id FROM guest WHERE auth_token_hash = 'missing-valid'", Long.class));
      for (String token : new String[]{"missing-valid", "active-stale"}) {
        assertThat(sessionRow(upgradeJdbc, token)).containsEntry("expires_at",
            upgradeJdbc.queryForMap("SELECT expires_at FROM guest WHERE auth_token_hash = ?", token)
                .get("expires_at"));
      }
      var renewed = sessionRow(upgradeJdbc, "active-stale");
      assertThat(renewed).containsEntry("id", before.get("active-stale").get("id"))
          .containsEntry("created_at", before.get("active-stale").get("created_at"));

      // 정확히 만료된 토큰과 이미 만료된 토큰은 보완하지 않고 폐기·만료 이력은 그대로 둔다.
      assertThat(upgradeJdbc.queryForList("""
          SELECT token_hash FROM guest_session WHERE token_hash IN ('missing-at-expiry', 'missing-expired')
          """, String.class)).isEmpty();
      for (String token : new String[]{"session-at-expiry", "session-expired", "session-revoked", "legacy-expired"}) {
        assertThat(sessionRow(upgradeJdbc, token)).isEqualTo(before.get(token));
      }
    } finally {
      upgradeJdbc.execute("DROP SCHEMA IF EXISTS " + upgradeSchema + " CASCADE");
    }
  }

  @Test
  void rejectsDuplicateIdentityLinks() {
    long firstGuest = insertGuest("첫 번째 게스트");
    long secondGuest = insertGuest("두 번째 게스트");
    String issuer = "https://accounts.google.com";
    insertIdentity(firstGuest, "GOOGLE", issuer, "duplicate-subject");
    insertIdentity(firstGuest, "KAKAO", "https://kauth.kakao.com", "duplicate-subject");

    assertThatThrownBy(() -> insertIdentity(secondGuest, "GOOGLE", issuer, "duplicate-subject"))
        .isInstanceOf(DuplicateKeyException.class).hasMessageContaining("uq_guest_identity_issuer_subject");
    assertThatThrownBy(() -> insertIdentity(firstGuest, "GOOGLE", issuer, "different-subject"))
        .isInstanceOf(DuplicateKeyException.class).hasMessageContaining("uq_guest_identity_guest_provider");
  }

  @Test
  void storesMultipleSessionsForOneGuest() {
    long guestId = insertGuest("여러 세션 게스트");
    insertSession(guestId, "desktop-token-hash");
    insertSession(guestId, "mobile-token-hash");

    assertThat(jdbc.queryForList("SELECT token_hash FROM guest_session WHERE guest_id = ?", String.class, guestId))
        .containsExactlyInAnyOrder("desktop-token-hash", "mobile-token-hash");
  }

  @Test
  void deletesIdentityAndSessionsWithTheirGuest() {
    long deletedGuest = insertGuest("삭제할 게스트");
    long remainingGuest = insertGuest("유지할 게스트");
    insertIdentity(deletedGuest, "GOOGLE", "https://accounts.google.com", "deleted-subject");
    insertIdentity(remainingGuest, "KAKAO", "https://kauth.kakao.com", "remaining-subject");
    insertSession(deletedGuest, "deleted-token-hash");
    insertSession(remainingGuest, "remaining-token-hash");

    assertThat(jdbc.update("DELETE FROM guest WHERE guest_id = ?", deletedGuest)).isEqualTo(1);
    assertThat(jdbc.queryForList("SELECT subject FROM guest_identity WHERE guest_id = ?", String.class, deletedGuest))
        .isEmpty();
    assertThat(jdbc.queryForList("SELECT token_hash FROM guest_session WHERE guest_id = ?", String.class, deletedGuest))
        .isEmpty();
    assertThat(jdbc.queryForList("SELECT subject FROM guest_identity WHERE guest_id = ?", String.class, remainingGuest))
        .containsExactly("remaining-subject");
    assertThat(jdbc.queryForList("SELECT token_hash FROM guest_session WHERE guest_id = ?", String.class, remainingGuest))
        .containsExactly("remaining-token-hash");
  }

  private long insertGuest(String nickname) {
    return jdbc.queryForObject("""
        INSERT INTO guest (auth_token_hash, nickname, character_type, drink_type, last_seen_at, expires_at)
        VALUES (?, ?, 'Default_Male', 'Americano_ICE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP + INTERVAL '30 days')
        RETURNING guest_id
        """, Long.class, UUID.randomUUID().toString(), nickname);
  }

  private static DriverManagerDataSource postgresDataSource(String schemaName) {
    String url = System.getenv("GUEST_DELETION_POSTGRES_URL");
    return new DriverManagerDataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schemaName,
        System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres"),
        System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", ""));
  }

  private static void insertReconciliationFixtures(JdbcTemplate jdbc) {
    // 기존 토큰 기한과 세션 기한을 독립적으로 지정하고, 세션 기한이 없는 토큰에는 행을 만들지 않는다.
    jdbc.update("""
        WITH fixtures(token_hash, guest_offset, session_offset, revoked) AS (VALUES
            ('missing-valid', INTERVAL '1 microsecond', NULL::interval, false),
            ('missing-at-expiry', INTERVAL '0 microseconds', NULL::interval, false),
            ('missing-expired', INTERVAL '-1 microsecond', NULL::interval, false),
            ('active-stale', INTERVAL '30 days', INTERVAL '1 day', false),
            ('session-at-expiry', INTERVAL '30 days', INTERVAL '0 microseconds', false),
            ('session-expired', INTERVAL '30 days', INTERVAL '-1 microsecond', false),
            ('session-revoked', INTERVAL '30 days', INTERVAL '1 day', true),
            ('legacy-expired', INTERVAL '-1 microsecond', INTERVAL '1 day', false)
        ), inserted_guests AS (
            INSERT INTO guest (auth_token_hash, nickname, character_type, drink_type, last_seen_at, expires_at)
            SELECT token_hash, '세션 보정 게스트', 'Default_Male', 'Americano_ICE',
                CURRENT_TIMESTAMP - INTERVAL '1 day', CURRENT_TIMESTAMP + guest_offset
            FROM fixtures
            RETURNING guest_id, auth_token_hash
        )
        INSERT INTO guest_session (guest_id, token_hash, created_at, expires_at, revoked_at)
        SELECT g.guest_id, f.token_hash, CURRENT_TIMESTAMP - INTERVAL '1 day',
            CURRENT_TIMESTAMP + f.session_offset,
            CASE WHEN f.revoked THEN CURRENT_TIMESTAMP - INTERVAL '1 hour' END
        FROM inserted_guests g
        JOIN fixtures f ON f.token_hash = g.auth_token_hash
        WHERE f.session_offset IS NOT NULL
        """);
  }

  private static Map<String, Object> sessionRow(JdbcTemplate jdbc, String tokenHash) {
    return jdbc.queryForMap("SELECT * FROM guest_session WHERE token_hash = ?", tokenHash);
  }

  private Map<String, Object> readGuest(long guestId) {
    return jdbc.queryForMap("SELECT * FROM guest WHERE guest_id = ?", guestId);
  }

  private void insertIdentity(long guestId, String provider, String issuer, String subject) {
    jdbc.update("INSERT INTO guest_identity (guest_id, provider, issuer, subject) VALUES (?, ?, ?, ?)",
        guestId, provider, issuer, subject);
  }

  private void insertSession(long guestId, String tokenHash) {
    jdbc.update("""
        INSERT INTO guest_session (guest_id, token_hash, expires_at)
        VALUES (?, ?, CURRENT_TIMESTAMP + INTERVAL '30 days')
        """, guestId, tokenHash);
  }
}
