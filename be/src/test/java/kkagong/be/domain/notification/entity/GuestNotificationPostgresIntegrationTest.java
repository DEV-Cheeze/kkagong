package kkagong.be.domain.notification.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.notification.enums.GuestNotificationType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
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
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class GuestNotificationPostgresIntegrationTest {

  private static final String SCHEMA = "notification_test_" + UUID.randomUUID().toString().replace("-", "");
  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final Instant CREATED_AT = Instant.parse("2026-03-07T12:00:00Z");

  @PersistenceContext
  private EntityManager entityManager;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", GuestNotificationPostgresIntegrationTest::jdbcUrl);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
  }

  @AfterAll
  static void dropTestSchema() {
    var cleanupJdbc = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), POSTGRES_USER, POSTGRES_PASSWORD));
    cleanupJdbc.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  void storesPersonalNotificationTypesAndExpiresExactlyNinetyDaysAfterCreation() {
    assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '32'", Boolean.class))
        .isTrue();
    var transaction = new TransactionTemplate(transactionManager);
    var personalTypes = List.of(
        GuestNotificationType.INQUIRY_RECEIVED, GuestNotificationType.INQUIRY_ANSWERED,
        GuestNotificationType.REPORT_RECEIVED, GuestNotificationType.REPORT_RESOLVED,
        GuestNotificationType.SANCTION_APPLIED, GuestNotificationType.SANCTION_RELEASED);
    long guestId = transaction.execute(ignored -> {
      // 일광 절약 시간 전환을 지나도 보관 기간은 UTC 기준으로 계산한다.
      jdbc.execute("SET LOCAL TIME ZONE 'America/New_York'");
      var guest = persistGuest("알림 수신자");
      for (var type : personalTypes) {
        entityManager.persist(new GuestNotification(guest, type, 1L, CREATED_AT));
      }
      return guest.getGuestId();
    });

    transaction.executeWithoutResult(ignored -> {
      var notifications = entityManager.createQuery("""
          SELECT n FROM GuestNotification n WHERE n.guest.guestId = :guestId
          """, GuestNotification.class).setParameter("guestId", guestId).getResultList();
      assertThat(notifications).extracting(GuestNotification::getType)
          .containsExactlyInAnyOrderElementsOf(personalTypes);
      assertThat(notifications).allSatisfy(notification -> {
        assertThat(notification.getReadAt()).isNull();
        assertThat(notification.getExpiresAt()).isEqualTo(CREATED_AT.plus(90, ChronoUnit.DAYS));
      });
    });

    assertThatThrownBy(() -> transaction.executeWithoutResult(ignored -> jdbc.update("""
        INSERT INTO guest_notification (guest_id, type, source_id, created_at)
        VALUES (?, 'REPORT_RECEIVED', 1, ?)
        """, guestId, CREATED_AT.atOffset(ZoneOffset.UTC)))).isInstanceOf(DuplicateKeyException.class);

    // 공지 알림은 V43 공용 테이블에만 저장되므로 개인 알림 테이블은 이를 거부한다.
    assertThatThrownBy(() -> transaction.executeWithoutResult(ignored -> jdbc.update("""
        INSERT INTO guest_notification (guest_id, type, source_id, created_at)
        VALUES (?, 'NOTICE_PUBLISHED', 1, ?)
        """, guestId, CREATED_AT.atOffset(ZoneOffset.UTC))))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("guest_notification_type");
  }

  @Test
  void keepsNotificationAfterSourceDeletionAndRemovesItAfterRecipientDeletion() {
    var transaction = new TransactionTemplate(transactionManager);
    var fixture = transaction.execute(ignored -> {
      var guest = persistGuest("문의 수신자");
      long inquiryId = jdbc.queryForObject("""
          INSERT INTO inquiry (guest_id, title, body) VALUES (?, '문의 제목', '문의 내용') RETURNING id
          """, Long.class, guest.getGuestId());
      var notification = new GuestNotification(guest, GuestNotificationType.INQUIRY_RECEIVED, inquiryId, CREATED_AT);
      entityManager.persist(notification);
      return new NotificationFixture(guest.getGuestId(), inquiryId, notification.getId());
    });

    transaction.executeWithoutResult(ignored -> jdbc.update("DELETE FROM inquiry WHERE id = ?", fixture.inquiryId()));
    assertThat(jdbc.queryForObject("SELECT source_id FROM guest_notification WHERE id = ?",
        Long.class, fixture.notificationId())).isEqualTo(fixture.inquiryId());

    transaction.executeWithoutResult(ignored -> jdbc.update("DELETE FROM guest WHERE guest_id = ?", fixture.guestId()));
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM guest_notification WHERE id = ?",
        Long.class, fixture.notificationId())).isZero();
  }

  private Guest persistGuest(String nickname) {
    var guest = Guest.create(null, nickname, null);
    guest.assignToken(UUID.randomUUID().toString());
    entityManager.persist(guest);
    entityManager.flush();
    return guest;
  }

  private static String jdbcUrl() {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  private record NotificationFixture(long guestId, long inquiryId, long notificationId) {
  }
}
