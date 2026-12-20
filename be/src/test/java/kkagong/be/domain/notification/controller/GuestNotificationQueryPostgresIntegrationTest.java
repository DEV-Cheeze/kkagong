package kkagong.be.domain.notification.controller;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.service.AuthService;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.domain.notification.service.GuestNotificationCleanupScheduler;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(properties = {
    "spring.jpa.show-sql=false",
    "kkagong.guest.expiration-cleanup-cron=-",
    "kkagong.guest.access-ip-cleanup-cron=-",
    "kkagong.notification.expiration-cleanup-cron=-"
})
@AutoConfigureMockMvc
@ActiveProfiles("postgresql")
class GuestNotificationQueryPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final String SCHEMA = "notification_query_" + UUID.randomUUID().toString().replace("-", "");
  private static final String PATH = "/api/v1/notifications";
  private static final String UNREAD_PATH = PATH + "/unread-count";
  private static final String MARK_READ_PATH = PATH + "/{notificationId}/read";
  private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-17T01:00:00Z");

  @Autowired
  private MockMvc mvc;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @Autowired
  private GuestService guestService;

  @Autowired
  private AuthService authService;

  @Autowired
  private GuestNotificationCleanupScheduler notificationCleanup;

  @TestConfiguration(proxyBeanMethods = false)
  static class FixedClockConfig {

    @Bean
    @Primary
    Clock notificationTestClock() {
      return Clock.fixed(NOW.toInstant(), ZoneOffset.UTC);
    }
  }

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", GuestNotificationQueryPostgresIntegrationTest::jdbcUrl);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
  }

  @AfterAll
  static void dropTestSchema() {
    var cleanup = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  @DisplayName("본인 알림을 최신순으로 조회하고 생성 후 90일에 도달한 알림은 미확인 수에서도 제외한다")
  void listsOwnedUnexpiredNotificationsAndCountsOnlyUnreadOnes() throws Exception {
    var owner = signUp("알림 수신자");
    var other = signUp("다른 수신자");
    var sameTime = NOW.minusHours(1);
    long first = insertNotification(owner.id(), "REPORT_RECEIVED", 1, sameTime, null);
    long second = insertNotification(owner.id(), "REPORT_RECEIVED", 2, sameTime, sameTime.plusMinutes(1));
    long beforeExpiration = insertNotification(owner.id(), "REPORT_RECEIVED", 3, NOW.minusDays(90).plusNanos(1000), null);
    insertNotification(owner.id(), "REPORT_RECEIVED", 4, NOW.minusDays(90), null);
    insertNotification(other.id(), "REPORT_RECEIVED", 1, NOW.minusMinutes(1), null);

    mvc.perform(get(PATH).cookie(owner.cookie()).param("size", "2"))
        .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(jsonPath("$.data.page").value(0)).andExpect(jsonPath("$.data.size").value(2))
        .andExpect(jsonPath("$.data.hasNext").value(true)).andExpect(jsonPath("$.data.totalElements").doesNotExist())
        .andExpect(jsonPath("$.data.notifications.length()").value(2))
        .andExpect(jsonPath("$.data.notifications[0].notificationId").value(second))
        .andExpect(jsonPath("$.data.notifications[0].readAt").value(sameTime.plusMinutes(1).toInstant().toString()))
        .andExpect(jsonPath("$.data.notifications[1].notificationId").value(first));

    mvc.perform(get(PATH).cookie(owner.cookie()).param("page", "1").param("size", "2"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.hasNext").value(false))
        .andExpect(jsonPath("$.data.notifications.length()").value(1))
        .andExpect(jsonPath("$.data.notifications[0].notificationId").value(beforeExpiration));

    mvc.perform(get(UNREAD_PATH).cookie(owner.cookie()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(2));
  }

  @Test
  @DisplayName("원본이 사라지거나 권한이 달라져도 일반 알림은 유지하고 원본 정보는 숨긴다")
  void hidesSourceAfterDeletionOrLossOfAccess() throws Exception {
    var reporter = signUp("신고자");
    var target = signUp("신고 대상");
    long inquiryId = transaction().execute(ignored -> jdbc.queryForObject("""
        INSERT INTO inquiry (guest_id, title, body) VALUES (?, '문의 제목', '문의 본문') RETURNING id
        """, Long.class, reporter.id()));
    long reportId = transaction().execute(ignored -> jdbc.queryForObject("""
        INSERT INTO report (reporter_guest_id, target_guest_id, type, status, occurred_at, target_nickname,
            internal_review, public_result, result_type, assigned_at, resolved_at)
        VALUES (?, ?, 'OFFENSIVE_BEHAVIOR', 'RESOLVED', ?, '사건 당시 닉네임', '내부 판단', '검토 완료',
            'NO_ACTION', ?, ?) RETURNING id
        """, Long.class, reporter.id(), target.id(), NOW.minusHours(1), NOW.minusMinutes(30), NOW.minusMinutes(1)));
    insertNotification(reporter.id(), "INQUIRY_RECEIVED", inquiryId, NOW.minusMinutes(5), null);
    long resultNotification = insertNotification(reporter.id(), "REPORT_RESOLVED", reportId, NOW, null);
    insertNotification(target.id(), "REPORT_RESOLVED", reportId, NOW, null);

    mvc.perform(get(PATH).cookie(reporter.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.notifications[0].source.reportId").value(reportId))
        .andExpect(jsonPath("$.data.notifications[0].source.resultType").value("NO_ACTION"))
        .andExpect(jsonPath("$.data.notifications[0].source.publicResult").value("검토 완료"))
        .andExpect(jsonPath("$.data.notifications[0].source.internalReview").doesNotExist())
        .andExpect(jsonPath("$.data.notifications[1].source.inquiryId").value(inquiryId));
    mvc.perform(get(PATH).cookie(target.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.notifications[0].source").value(nullValue()));

    transaction().executeWithoutResult(ignored -> {
      jdbc.update("DELETE FROM inquiry WHERE id = ?", inquiryId);
      jdbc.update("DELETE FROM guest WHERE guest_id = ?", target.id());
    });

    mvc.perform(get(PATH).cookie(reporter.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.notifications.length()").value(2))
        .andExpect(jsonPath("$.data.notifications[0].notificationId").value(resultNotification))
        .andExpect(jsonPath("$.data.notifications[0].message").value("신고 처리가 완료됐어요."))
        .andExpect(jsonPath("$.data.notifications[0].source").value(nullValue()))
        .andExpect(jsonPath("$.data.notifications[1].source").value(nullValue()));
  }

  @Test
  @DisplayName("알림 목록과 미확인 수는 GET·HEAD 모두 쿠키가 필요하다")
  void authenticatesGetAndHeadAndValidatesPagination() throws Exception {
    for (String path : new String[] {PATH, UNREAD_PATH}) {
      mvc.perform(get(path)).andExpect(status().isUnauthorized());
      mvc.perform(head(path)).andExpect(status().isUnauthorized());
    }

    var guest = signUp("새 게스트");
    mvc.perform(head(PATH).cookie(guest.cookie())).andExpect(status().isOk());
    mvc.perform(head(UNREAD_PATH).cookie(guest.cookie())).andExpect(status().isOk());
    mvc.perform(get(UNREAD_PATH).cookie(guest.cookie()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(0));
    mvc.perform(get(PATH).cookie(guest.cookie()).param("page", "-1")).andExpect(status().isBadRequest());
    mvc.perform(get(PATH).cookie(guest.cookie()).param("size", "101")).andExpect(status().isBadRequest());
  }

  @Test
  @DisplayName("두 탭에서 같은 알림을 읽어도 한 번만 반영하고 재요청에는 최초 읽음 시각을 반환한다")
  void marksOwnedNotificationReadAndPreservesReadAtOnRetry() throws Exception {
    var guest = signUp("알림 읽는 게스트");
    var firstReadAt = NOW.minusMinutes(30);
    long alreadyRead = insertNotification(guest.id(), "REPORT_RECEIVED", 1, NOW.minusHours(1), firstReadAt);
    long unread = insertNotification(guest.id(), "REPORT_RECEIVED", 2, NOW.minusDays(90).plusNanos(1000), null);
    mvc.perform(get(UNREAD_PATH).cookie(guest.cookie()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(1));

    var bothTabs = new CyclicBarrier(2);
    Callable<Void> tab = () -> {
      bothTabs.await(5, SECONDS);
      mvc.perform(put(MARK_READ_PATH, unread).cookie(guest.cookie()))
          .andExpect(status().isOk()).andExpect(jsonPath("$.data.notificationId").value(unread))
          .andExpect(jsonPath("$.data.readAt").value(NOW.toInstant().toString()));
      return null;
    };
    try (var executor = Executors.newFixedThreadPool(2)) {
      for (var result : executor.invokeAll(List.of(tab, tab), 10, SECONDS)) {
        result.get();
      }
    }

    mvc.perform(put(MARK_READ_PATH, alreadyRead).cookie(guest.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.readAt").value(firstReadAt.toInstant().toString()));
    mvc.perform(get(PATH).cookie(guest.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.notifications[0].readAt").value(firstReadAt.toInstant().toString()))
        .andExpect(jsonPath("$.data.notifications[1].readAt").value(NOW.toInstant().toString()));
    mvc.perform(get(UNREAD_PATH).cookie(guest.cookie()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(0));
  }

  @Test
  @DisplayName("같은 쿠키로 재방문해도 최초 읽음 시각과 미확인 수가 유지된다")
  void preservesReadStateAndUnreadCountAfterRevisit() throws Exception {
    var guest = signUp("알림 재방문");
    // 이전 방문의 읽음 시각을 준비해 재방문 시각으로 덮어쓰는 경우도 검출한다.
    var firstReadAt = NOW.minusDays(1);
    long readId = insertNotification(guest.id(), "REPORT_RECEIVED", 1, firstReadAt.minusMinutes(5), firstReadAt);
    long unreadId = insertNotification(guest.id(), "REPORT_RECEIVED", 2, NOW.minusMinutes(5), null);
    mvc.perform(get(UNREAD_PATH).secure(true).cookie(guest.cookie()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(1));

    mvc.perform(post("/api/v1/guests/me").secure(true).cookie(guest.cookie()))
        .andExpect(status().isOk()).andExpect(cookie().value(guest.cookie().getName(), guest.cookie().getValue()));

    mvc.perform(get(PATH).secure(true).cookie(guest.cookie()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.notifications.length()").value(2))
        .andExpect(jsonPath("$.data.notifications[0].notificationId").value(unreadId))
        .andExpect(jsonPath("$.data.notifications[0].readAt").value(nullValue()))
        .andExpect(jsonPath("$.data.notifications[1].notificationId").value(readId))
        .andExpect(jsonPath("$.data.notifications[1].readAt").value(firstReadAt.toInstant().toString()));
    mvc.perform(get(UNREAD_PATH).secure(true).cookie(guest.cookie()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(1));
  }

  @Test
  @DisplayName("미인증 요청은 401이며 타인·없는·만료된 알림은 모두 404다")
  void rejectsReadForUnauthenticatedOrUnavailableNotifications() throws Exception {
    var owner = signUp("알림 수신자");
    var other = signUp("다른 게스트");
    long unread = insertNotification(owner.id(), "REPORT_RECEIVED", 1, NOW.minusMinutes(1), null);
    long expired = insertNotification(owner.id(), "REPORT_RECEIVED", 2, NOW.minusDays(90), null);

    mvc.perform(put(MARK_READ_PATH, unread)).andExpect(status().isUnauthorized());
    mvc.perform(put(MARK_READ_PATH, unread).cookie(other.cookie())).andExpect(status().isNotFound());
    mvc.perform(put(MARK_READ_PATH, expired).cookie(owner.cookie())).andExpect(status().isNotFound());
    mvc.perform(put(MARK_READ_PATH, Long.MAX_VALUE).cookie(owner.cookie())).andExpect(status().isNotFound());

    assertThat(jdbc.queryForList("SELECT read_at FROM guest_notification WHERE id IN (?, ?) ORDER BY id",
        OffsetDateTime.class, unread, expired)).containsExactly(null, null);
  }

  @Test
  @DisplayName("만료 배치는 생성 후 90일 직전 알림을 보존하고 정확히 90일부터 삭제한다")
  void deletesNotificationsAtOrPastNinetyDays() {
    var guest = signUp("알림 만료 대상");
    var cutoff = NOW.minusDays(90);
    long justBeforeExpiry = insertNotification(guest.id(), "REPORT_RECEIVED", 1, cutoff.plusNanos(1000), null);
    insertNotification(guest.id(), "REPORT_RECEIVED", 2, cutoff, null);
    // 읽음 시각이 최근이어도 보관 기한은 생성 시각부터 계산한다.
    insertNotification(guest.id(), "REPORT_RECEIVED", 3, cutoff.minusNanos(1000), NOW.minusMinutes(1));

    notificationCleanup.deleteExpiredNotifications();

    assertThat(jdbc.queryForList("SELECT id FROM guest_notification WHERE guest_id = ?", Long.class, guest.id()))
        .containsExactly(justBeforeExpiry);
  }

  private long insertNotification(long guestId, String type, long sourceId, OffsetDateTime createdAt,
      OffsetDateTime readAt) {
    return transaction().execute(ignored -> jdbc.queryForObject("""
        INSERT INTO guest_notification (guest_id, type, source_id, created_at, read_at)
        VALUES (?, ?, ?, ?, ?) RETURNING id
        """, Long.class, guestId, type, sourceId, createdAt, readAt));
  }

  private GuestSession signUp(String nickname) {
    String token = guestService.guestSignUp(new GuestSignUpRequest(nickname, null, null));
    return new GuestSession(authService.validateHttpSession(token), new Cookie("guestId", token));
  }

  private TransactionTemplate transaction() {
    return new TransactionTemplate(transactionManager);
  }

  private static String jdbcUrl() {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  private record GuestSession(long id, Cookie cookie) {
  }
}
