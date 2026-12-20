package kkagong.be.domain.guest.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
    String url = System.getenv("GUEST_DELETION_POSTGRES_URL");
    var source = new DriverManagerDataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema,
        System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres"),
        System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", ""));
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
