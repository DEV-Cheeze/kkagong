package kkagong.be.domain.guest.service;

import static java.util.concurrent.TimeUnit.SECONDS;
import static kkagong.be.domain.admin.entity.CaseEvidenceAudit.EvidenceType.INQUIRY_ATTACHMENT;
import static kkagong.be.domain.admin.entity.CaseEvidenceAudit.EvidenceType.INQUIRY_ORIGINAL;
import static kkagong.be.domain.admin.entity.CaseEvidenceAudit.EvidenceType.REPORT_ORIGINAL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.lang.reflect.Type;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import kkagong.be.domain.admin.entity.CaseEvidenceAudit.EvidenceType;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.admin.service.AdminInquiryService;
import kkagong.be.domain.admin.service.CaseEvidencePurgeCandidates;
import kkagong.be.domain.admin.service.CaseEvidencePurgeCandidates.Material;
import kkagong.be.domain.guest.dto.DailyFocusSaveSnapshot;
import kkagong.be.domain.guest.dto.FocusQueryJson;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.repository.GuestIdentityRepository;
import kkagong.be.domain.guest.repository.GuestRepository;
import kkagong.be.domain.inquiry.service.S3InquiryAttachmentStorage;
import kkagong.be.domain.room.service.RoomService;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.room.RoomManager;
import org.assertj.core.groups.Tuple;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import tools.jackson.databind.ObjectMapper;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "server.address=127.0.0.1",
    "spring.jpa.show-sql=false",
    "kkagong.guest.expiration-cleanup-cron=-",
    "kkagong.guest.access-ip-cleanup-cron=-",
    "kkagong.notification.expiration-cleanup-cron=-"
})
@AutoConfigureMockMvc
@ActiveProfiles("postgresql")
@Import(GuestDeletionPostgresIntegrationTest.DeletionClockConfiguration.class)
@RecordApplicationEvents
@DirtiesContext
class GuestDeletionPostgresIntegrationTest {

  private static final String SCHEMA = "guest_deletion_" + UUID.randomUUID().toString().replace("-", "");
  private static final String IPV4_ADDRESS = "192.0.2.17";
  private static final List<String> GUEST_TABLES = List.of(
      "guest", "guest_setting", "guest_sound_setting", "todo", "daily_focus", "guest_last_access_ip");
  private static final String ADMIN_AUTH_PATH = "/api/v1/admin/auth";
  private static final String ADMIN_DELETION_PATH = "/api/v1/admin/guests/{guestId}";
  private static final String PUBLIC_NOTICES_PATH = "/api/v1/notices";
  private static final String NOTIFICATIONS_PATH = "/api/v1/notifications";
  private static final String ADMIN_LOGIN_ID = "deletion-initial-admin";
  private static final String OPERATOR_PASSWORD = "deletion-test-password";
  private static final String DELETION_REASON = "운영 정책 위반 자료 삭제";
  private static final String DELETION_BODY = """
      {"reason":"  %s  "}
      """.formatted(DELETION_REASON);
  private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);

  @LocalServerPort
  private int port;

  @Autowired
  private MockMvc mvc;

  @Autowired
  private ApplicationEvents applicationEvents;

  @Autowired
  private AdminInquiryService adminInquiries;

  @MockitoBean(enforceOverride = true)
  private S3InquiryAttachmentStorage attachmentStorage;

  @Autowired
  private ObjectMapper objectMapper;

  @Autowired
  private OperatorAccountRepository operatorAccounts;

  @Autowired
  private PasswordEncoder passwordEncoder;

  @Autowired
  private SessionTokenGenerator sessionTokens;

  @Autowired
  private RoomService roomService;

  @Autowired
  private RoomManager roomManager;

  @Autowired
  private SimpUserRegistry stompUsers;

  @Autowired
  private InMemoryTimerStore timerStore;

  @Autowired
  private InMemoryVisitStore visitStore;

  @Autowired
  @Qualifier("taskScheduler")
  private ThreadPoolTaskScheduler timerScheduler;

  @Autowired
  private GuestDeletionService deletionService;

  @Autowired
  private GuestExpirationScheduler expirationScheduler;

  @Autowired
  private ChunkWriter chunkWriter;

  @Autowired
  private GuestRepository guestRepository;

  @Autowired
  private GuestIdentityRepository guestIdentities;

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
    registry.add("kkagong.admin.bootstrap.login-id", () -> ADMIN_LOGIN_ID);
    registry.add("kkagong.admin.bootstrap.password", () -> OPERATOR_PASSWORD);
  }

  @AfterAll
  static void dropTestSchema() {
    dropSchema(SCHEMA);
  }

  @BeforeEach
  void clearGuestsAndNotices() {
    new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
      jdbcTemplate.update("DELETE FROM guest");
      jdbcTemplate.update("DELETE FROM notice");
    });
  }

  @Test
  @DisplayName("관리자 삭제에서 운영 권한·CSRF·사유·대상 존재 여부를 검사한다")
  void validatesAdminDeletionRequests() throws Exception {
    LocalDateTime expiresAt = LocalDateTime.now().plusDays(1);
    long guestId = createGuestWithOwnedRows(expiresAt);
    long managerGuestId = createGuestWithOwnedRows(expiresAt);
    String managerLoginId = "deletion-manager";
    var managerAccount = OperatorAccount.createManager(managerGuestId);
    managerAccount.registerManagerCredentials(managerLoginId, passwordEncoder.encode(OPERATOR_PASSWORD));
    operatorAccounts.saveAndFlush(managerAccount);

    var anonymous = new MockHttpSession();
    mvc.perform(adminDeletion(anonymous, readCsrf(anonymous), guestId, DELETION_BODY))
        .andExpect(status().isUnauthorized());

    var manager = login(managerLoginId);
    mvc.perform(adminDeletion(manager, readCsrf(manager), guestId, DELETION_BODY))
        .andExpect(status().isForbidden());

    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    mvc.perform(adminDeletion(admin, guestId, DELETION_BODY)).andExpect(status().isForbidden());
    mvc.perform(adminDeletion(admin, guestId, DELETION_BODY).header(csrf.name(), "invalid-token"))
        .andExpect(status().isForbidden());

    for (String body : List.of("{}", "{\"reason\":null}", "{\"reason\":\"  \"}")) {
      mvc.perform(adminDeletion(admin, csrf, guestId, body)).andExpect(status().isBadRequest());
    }
    long missingGuestId = Long.MAX_VALUE;
    mvc.perform(adminDeletion(admin, csrf, missingGuestId, DELETION_BODY))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value(ErrorCode.ADMIN_TARGET_GUEST_NOT_FOUND.getMessage()));

    assertGuestRows(guestId, 1);
    assertThat(readDeletionAudits(guestId)).isEmpty();
    assertThat(readDeletionAudits(missingGuestId)).isEmpty();
  }

  @ParameterizedTest(name = "{0} 후 D-015 보관·파기 판정")
  @EnumSource(DeletionPath.class)
  @DisplayName("V30에서 본인 삭제·관리자 삭제·30일 미접속 만료는 같은 D-015 규칙을 적용한다")
  void allDeletionPathsApplyCaseEvidenceRetention(DeletionPath path) throws Exception {
    assertThat(jdbcTemplate.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '30'",
        Boolean.class)).isTrue();
    LocalDateTime now = LocalDateTime.now();
    long guestId = createGuestWithOwnedRows(path == DeletionPath.INACTIVITY_EXPIRATION
        ? now.minusMinutes(1) : now.plusDays(1));
    long reporterId = createGuestWithOwnedRows(now.plusDays(1));
    var operator = operatorAccounts.findByLoginId(ADMIN_LOGIN_ID).orElseThrow();
    var cases = prepareDeletionCases(guestId, reporterId, operator.getOperatorId());

    deleteThrough(path, guestId);

    assertGuestRows(guestId, 0);
    assertThat(applicationEvents.stream(GuestDeleted.class).map(GuestDeleted::guestId).toList())
        .containsExactly(guestId);
    var expiredReport = new Material(REPORT_ORIGINAL, cases.reportId(), cases.reportId());
    var unapprovedFile = new Material(INQUIRY_ATTACHMENT, cases.completedInquiryId(), cases.unapprovedFileId());
    var pendingOriginal = new Material(INQUIRY_ORIGINAL, cases.pendingInquiryId(), cases.pendingInquiryId());
    var pendingFile = new Material(INQUIRY_ATTACHMENT, cases.pendingInquiryId(), cases.pendingFileId());
    assertThat(casePurgeCandidates()).containsExactlyInAnyOrder(expiredReport, unapprovedFile);

    // 삭제 전에 완료된 사건은 승인 상태와 기한을 적용하고 진행 중인 사건은 그대로 처리할 수 있다.
    await().alias("커밋 이후 완료된 사건 파기").atMost(8, SECONDS).untilAsserted(() -> {
      assertThat(attachmentIds(cases.completedInquiryId())).containsExactly(cases.approvedFileId());
      assertThat(jdbcTemplate.queryForMap("SELECT * FROM report WHERE id = ?", cases.reportId()))
          .containsEntry("target_guest_id", null).containsEntry("reporter_guest_id", reporterId)
          .containsEntry("status", "RESOLVED").containsEntry("result_type", "NO_ACTION")
          .containsEntry("resolved_at", Timestamp.from(NOW.minus(91, ChronoUnit.DAYS)))
          .containsEntry("description", null).containsEntry("target_nickname", null);
    });
    assertThat(jdbcTemplate.queryForMap("SELECT * FROM inquiry WHERE id = ?", cases.completedInquiryId()))
        .containsEntry("guest_id", null).containsEntry("status", "ANSWERED")
        .containsEntry("body", "승인된 문의 원문").containsEntry("original_purged_at", null);
    assertThat(jdbcTemplate.queryForMap("SELECT * FROM inquiry WHERE id = ?", cases.pendingInquiryId()))
        .containsEntry("guest_id", null).containsEntry("status", "IN_PROGRESS")
        .containsEntry("body", "처리 중인 문의 원문");
    assertThat(attachmentIds(cases.pendingInquiryId())).containsExactly(cases.pendingFileId());

    // 삭제 뒤에 사건을 완료하면 이 시점에 처음으로 미승인 원문과 파일을 파기한다.
    adminInquiries.confirmAnswer(cases.pendingInquiryId(), operator.getOperatorId(), operator.getSessionVersion());
    assertThat(casePurgeCandidates()).containsExactlyInAnyOrder(expiredReport, unapprovedFile, pendingOriginal, pendingFile);
    await().alias("삭제 후 종결된 사건 파기 및 감사").atMost(8, SECONDS).untilAsserted(() -> {
      assertThat(attachmentIds(cases.pendingInquiryId())).isEmpty();
      assertThat(jdbcTemplate.queryForMap("SELECT * FROM inquiry WHERE id = ?", cases.pendingInquiryId()))
          .containsEntry("status", "ANSWERED").containsEntry("answered_at", Timestamp.from(NOW))
          .containsEntry("body", null);
      assertThat(casePurgeAudits(cases)).containsExactlyInAnyOrder(expiredReport, unapprovedFile, pendingOriginal, pendingFile);
    });
    verify(attachmentStorage).purge(evidenceObjectKey(cases.completedInquiryId(), 2));
    verify(attachmentStorage).purge(evidenceObjectKey(cases.pendingInquiryId(), 1));
    verifyNoMoreInteractions(attachmentStorage);
  }

  @ParameterizedTest(name = "{0} 후 공개 공지 좋아요 정리")
  @EnumSource(DeletionPath.class)
  @DisplayName("V31에서 게스트 삭제 경로마다 공개 공지 좋아요 수가 줄고 다른 게스트의 좋아요는 유지된다")
  void allDeletionPathsRemoveOnlyDeletedGuestsNoticeLikes(DeletionPath path) throws Exception {
    LocalDateTime now = LocalDateTime.now();
    long guestId = createGuestWithOwnedRows(path == DeletionPath.INACTIVITY_EXPIRATION
        ? now.minusMinutes(1) : now.plusDays(1));
    long otherGuestId = createGuestWithOwnedRows(now.plusDays(1));
    var otherGuestCookie = issueGuestCookie(otherGuestId);

    // 하나의 게시 공지에 삭제 대상과 유효한 다른 게스트의 좋아요를 준비한다.
    long noticeId = new TransactionTemplate(transactionManager).execute(ignored -> {
      long id = jdbcTemplate.queryForObject("""
          INSERT INTO notice (title, body, status, first_published_at)
          VALUES ('서비스 공지', '공지 본문', 'PUBLISHED', ?) RETURNING id
          """, Long.class, NOW.atOffset(ZoneOffset.UTC));
      jdbcTemplate.update("INSERT INTO notice_like (notice_id, guest_id) VALUES (?, ?), (?, ?)",
          id, guestId, id, otherGuestId);
      return id;
    });
    assertPublicNoticeLikes(noticeId, otherGuestCookie, 2);

    deleteThrough(path, guestId);

    assertThat(guestRepository.existsById(guestId)).isFalse();
    assertThat(jdbcTemplate.queryForList("SELECT guest_id FROM notice_like WHERE notice_id = ?",
        Long.class, noticeId)).containsExactly(otherGuestId);
    assertPublicNoticeLikes(noticeId, otherGuestCookie, 1);
  }

  @ParameterizedTest(name = "{0} 후 본인 알림 정리")
  @EnumSource(DeletionPath.class)
  @DisplayName("게스트 삭제 경로마다 해당 게스트의 읽은 알림과 미확인 알림만 삭제된다")
  void allDeletionPathsRemoveOnlyDeletedGuestsNotifications(DeletionPath path) throws Exception {
    LocalDateTime now = LocalDateTime.now();
    long guestId = createGuestWithOwnedRows(path == DeletionPath.INACTIVITY_EXPIRATION
        ? now.minusMinutes(1) : now.plusDays(1));
    long otherGuestId = createGuestWithOwnedRows(now.plusDays(1));
    var otherGuestCookie = issueGuestCookie(otherGuestId);
    var readAt = NOW.minus(1, ChronoUnit.HOURS).atOffset(ZoneOffset.UTC);
    var createdAt = readAt.minusMinutes(5);

    // 두 게스트에 같은 원본 키의 읽은 알림과 미확인 알림을 각각 준비한다.
    new TransactionTemplate(transactionManager).executeWithoutResult(ignored -> {
      for (long recipientId : List.of(guestId, otherGuestId)) {
        jdbcTemplate.update("""
            INSERT INTO guest_notification (guest_id, type, source_id, created_at, read_at)
            VALUES (?, 'REPORT_RECEIVED', 1, ?, ?), (?, 'REPORT_RECEIVED', 2, ?, NULL)
            """, recipientId, createdAt, readAt, recipientId, createdAt);
      }
    });
    assertThat(notificationIds(guestId)).hasSize(2);
    var otherNotificationIds = notificationIds(otherGuestId);
    assertThat(otherNotificationIds).hasSize(2);

    deleteThrough(path, guestId);

    assertThat(guestRepository.existsById(guestId)).isFalse();
    assertThat(notificationIds(guestId)).isEmpty();
    assertThat(notificationIds(otherGuestId)).isEqualTo(otherNotificationIds);
    mvc.perform(get(NOTIFICATIONS_PATH).secure(true).cookie(otherGuestCookie))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.notifications.length()").value(2))
        .andExpect(jsonPath("$.data.notifications[0].notificationId").value(otherNotificationIds.get(0)))
        .andExpect(jsonPath("$.data.notifications[0].readAt").value(nullValue()))
        .andExpect(jsonPath("$.data.notifications[1].notificationId").value(otherNotificationIds.get(1)))
        .andExpect(jsonPath("$.data.notifications[1].readAt").value(readAt.toInstant().toString()));
    mvc.perform(get(NOTIFICATIONS_PATH + "/unread-count").secure(true).cookie(otherGuestCookie))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(1));
  }

  private List<Long> notificationIds(long guestId) {
    return jdbcTemplate.queryForList("SELECT id FROM guest_notification WHERE guest_id = ? ORDER BY id DESC",
        Long.class, guestId);
  }

  private void assertPublicNoticeLikes(long noticeId, Cookie cookie, int count) throws Exception {
    // 비로그인 목록에서 전체 수를 보고, 다른 게스트의 쿠키로 상세에서 본인 선택 상태를 확인한다.
    mvc.perform(get(PUBLIC_NOTICES_PATH).secure(true)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.notices[0].noticeId").value(noticeId))
        .andExpect(jsonPath("$.data.notices[0].likeCount").value(count));
    mvc.perform(get(PUBLIC_NOTICES_PATH + "/{noticeId}", noticeId).secure(true).cookie(cookie))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.likeCount").value(count))
        .andExpect(jsonPath("$.data.likedByMe").value(true));
  }

  private void deleteThrough(DeletionPath path, long guestId) throws Exception {
    switch (path) {
      case SELF_DELETE -> mvc.perform(delete("/api/v1/guests/me").secure(true).cookie(issueGuestCookie(guestId)))
          .andExpect(status().isNoContent());
      case ADMIN_DELETE -> {
        var admin = login(ADMIN_LOGIN_ID);
        mvc.perform(adminDeletion(admin, readCsrf(admin), guestId, DELETION_BODY)).andExpect(status().isNoContent());
      }
      case INACTIVITY_EXPIRATION -> expirationScheduler.deleteExpiredGuests();
    }
  }

  private Cookie issueGuestCookie(long guestId) {
    String token = sessionTokens.generate();
    new TransactionTemplate(transactionManager).executeWithoutResult(ignored -> saveGuestCookie(guestId, token));
    return new Cookie("guestId", token);
  }

  private void saveGuestCookie(long guestId, String token) {
    // 테스트에서 직접 만든 게스트에 레거시 핸드셰이크와 HTTP 인증에 사용할 세션을 발급한다.
    jdbcTemplate.update("UPDATE guest SET auth_token_hash = ? WHERE guest_id = ?",
        sessionTokens.hashForLookup(token), guestId);
    jdbcTemplate.update("""
        INSERT INTO guest_session (guest_id, token_hash, expires_at)
        SELECT guest_id, auth_token_hash, expires_at FROM guest WHERE guest_id = ?
        """, guestId);
  }

  private DeletionCases prepareDeletionCases(long guestId, long reporterId, long operatorId) {
    return new TransactionTemplate(transactionManager).execute(ignored -> {
      var answeredAt = NOW.minus(1, ChronoUnit.DAYS).atOffset(ZoneOffset.UTC);
      var resolvedAt = NOW.minus(91, ChronoUnit.DAYS).atOffset(ZoneOffset.UTC);
      long pendingInquiry = insertInquiry(guestId, operatorId, "IN_PROGRESS", "처리 중인 문의 원문", answeredAt, null);
      long completedInquiry = insertInquiry(guestId, operatorId, "ANSWERED", "승인된 문의 원문", answeredAt, answeredAt);
      long pendingFile = insertEvidenceAttachment(pendingInquiry, 1);
      long approvedFile = insertEvidenceAttachment(completedInquiry, 1);
      long unapprovedFile = insertEvidenceAttachment(completedInquiry, 2);
      long report = jdbcTemplate.queryForObject("""
          INSERT INTO report (reporter_guest_id, target_guest_id, assignee_operator_id, type, status, description,
              occurred_at, room_id, target_nickname, result_type, assigned_at, resolved_at)
          VALUES (?, ?, ?, 'OTHER', 'RESOLVED', '신고 원문', ?, 42, '신고 대상', 'NO_ACTION', ?, ?) RETURNING id
          """, Long.class, reporterId, guestId, operatorId, resolvedAt.minusMinutes(5), resolvedAt, resolvedAt);
      approveEvidence(completedInquiry, null, null, operatorId, answeredAt);
      approveEvidence(null, null, approvedFile, operatorId, answeredAt);
      approveEvidence(null, report, null, operatorId, resolvedAt);
      return new DeletionCases(pendingInquiry, completedInquiry, report, pendingFile, approvedFile, unapprovedFile);
    });
  }

  private long insertInquiry(long guestId, long operatorId, String status, String body, OffsetDateTime assignedAt,
      OffsetDateTime answeredAt) {
    return jdbcTemplate.queryForObject("""
        INSERT INTO inquiry (guest_id, assignee_operator_id, status, title, body, public_answer, assigned_at, answered_at)
        VALUES (?, ?, ?, '계정 삭제 문의', ?, '문의 답변', ?, ?) RETURNING id
        """, Long.class, guestId, operatorId, status, body, assignedAt, answeredAt);
  }

  private long insertEvidenceAttachment(long inquiryId, int order) {
    return jdbcTemplate.queryForObject("""
        INSERT INTO inquiry_attachment (inquiry_id, object_key, original_filename, content_type, size_bytes, attachment_order)
        VALUES (?, ?, 'evidence.png', 'image/png', 32, ?) RETURNING id
        """, Long.class, inquiryId, evidenceObjectKey(inquiryId, order), order);
  }

  private void approveEvidence(Long inquiryId, Long reportId, Long attachmentId, long operatorId, OffsetDateTime completedAt) {
    jdbcTemplate.update("""
        INSERT INTO case_evidence_retention (inquiry_id, report_id, inquiry_attachment_id, proposed_by_operator_id,
            proposal_reason, proposed_at, decision, decided_by_operator_id, decision_reason, decided_at, purge_at)
        VALUES (?, ?, ?, ?, '사건 자료 보관 제안', ?, 'APPROVED', ?, '보관 승인', ?, ?)
        """, inquiryId, reportId, attachmentId, operatorId, completedAt.minusMinutes(2), operatorId,
        completedAt.minusMinutes(1), completedAt.plusDays(90));
  }

  private String evidenceObjectKey(long inquiryId, int order) {
    return "inquiries/deletion-" + inquiryId + "-" + order;
  }

  private List<Long> attachmentIds(long inquiryId) {
    return jdbcTemplate.queryForList("SELECT id FROM inquiry_attachment WHERE inquiry_id = ? ORDER BY attachment_order",
        Long.class, inquiryId);
  }

  private List<Material> casePurgeCandidates() {
    return applicationEvents.stream(CaseEvidencePurgeCandidates.class).flatMap(event -> event.materials().stream()).toList();
  }

  private List<Material> casePurgeAudits(DeletionCases cases) {
    return jdbcTemplate.query("""
        SELECT evidence_type, case_id, evidence_id FROM case_evidence_audit WHERE action = 'PURGE'
          AND ((evidence_type = 'REPORT_ORIGINAL' AND case_id = ?)
            OR (evidence_type IN ('INQUIRY_ORIGINAL', 'INQUIRY_ATTACHMENT') AND case_id IN (?, ?)))
        """, (row, index) -> new Material(EvidenceType.valueOf(row.getString(1)), row.getLong(2), row.getLong(3)),
        cases.reportId(), cases.pendingInquiryId(), cases.completedInquiryId());
  }

  @Test
  @DisplayName("V26 관리자 삭제는 감사 커밋에 실패하면 롤백하고, 성공한 뒤에만 두 탭과 공부 상태를 정리한다")
  void deletesGuestAndStudyStateOnlyAfterAuditCommits() throws Exception {
    assertThat(jdbcTemplate.queryForObject("""
        SELECT success FROM flyway_schema_history WHERE version = '26'
        """, Boolean.class)).isTrue();
    LocalDateTime expiresAt = LocalDateTime.now().plusDays(1);
    long guestId = createGuestWithOwnedRows(expiresAt);
    long otherGuestId = createGuestWithOwnedRows(expiresAt);
    long adminId = operatorAccounts.findByLoginId(ADMIN_LOGIN_ID).orElseThrow().getOperatorId();
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    var focusId = new DailyFocusId(guestId, LocalDate.ofInstant(NOW, FocusSettlementService.FOCUS_ZONE));
    var cookie = new Cookie("guestId", sessionTokens.generate());
    var transaction = new TransactionTemplate(transactionManager);
    transaction.executeWithoutResult(ignored -> {
      saveGuestCookie(guestId, cookie.getValue());
      jdbcTemplate.update("UPDATE daily_focus SET focus_date = ? WHERE guest_id = ?",
          focusId.getFocusDate(), guestId);
    });

    var stomp = new WebSocketStompClient(new StandardWebSocketClient());
    List<StompSession> tabs = new ArrayList<>();
    try {
      tabs.add(openGuestTab(stomp, cookie));
      tabs.add(openGuestTab(stomp, cookie));
      roomService.joinRoom(guestId);
      var seat = roomManager.findParticipation(guestId).orElseThrow();
      String roomTopic = "/topic/rooms/" + seat.roomId();
      for (StompSession tab : tabs) {
        subscribeToRoom(tab, roomTopic);
      }
      await().alias("두 탭의 방 구독 등록").atMost(5, SECONDS).untilAsserted(() ->
          assertThat(stompUsers.findSubscriptions(subscription -> roomTopic.equals(subscription.getDestination())))
              .hasSize(2));

      mvc.perform(post("/api/v1/timer/actions").secure(true).cookie(cookie)
              .contentType(MediaType.APPLICATION_JSON).content("{\"action\":\"START\"}"))
          .andExpect(status().isOk());
      TimerState running = timerStore.find(guestId).orElseThrow();
      assertThat(running.status()).isEqualTo(TimerState.Status.RUNNING);
      var scheduledTasks = timerScheduler.getScheduledThreadPoolExecutor().getQueue();
      assertThat(scheduledTasks).hasSize(1);
      Future<?> endReservation = (Future<?>) scheduledTasks.element();

      // DB에 저장된 60초에 메모리에서 정산한 45초와 저장 재시도 상태를 준비한다.
      timerStore.runWithExistingLock(guestId,
          () -> visitStore.addSettledFocus(guestId, Map.of(focusId.getFocusDate(), 45_000L)));
      visitStore.recordRetryableFailure(focusId, NOW, OptionalLong.of(45_000L));
      Runnable assertStudyStateRetained = () -> {
        assertThat(tabs).allMatch(StompSession::isConnected);
        assertThat(stompUsers.findSubscriptions(subscription -> roomTopic.equals(subscription.getDestination())))
            .hasSize(2);
        assertThat(roomManager.findParticipation(guestId)).contains(seat);
        assertThat(timerStore.find(guestId)).contains(running);
        assertThat(endReservation.isCancelled()).isFalse();
        assertThat(visitStore.findVisitStartedAt(guestId)).isEqualTo(NOW);
        assertThat(visitStore.findVisitByGuestId(guestId)).isEqualTo(45_000L);
        assertThat(visitStore.findDailyFocusByKey(focusId)).isEqualTo(105_000L);
        assertThat(visitStore.pendingWritesGuestIds()).contains(focusId);
        assertThat(visitStore.findAllRetryIds()).contains(focusId);
      };
      assertStudyStateRetained.run();

      // 앞선 테스트의 감사 행은 건너뛰고, 이번 삭제로 삽입한 감사 행의 FK는 커밋 시점에 검사한다.
      transaction.executeWithoutResult(ignored -> {
        jdbcTemplate.execute("CREATE TABLE guest_deletion_audit_test_allowed (guest_id BIGINT PRIMARY KEY)");
        jdbcTemplate.execute("""
            ALTER TABLE guest_deletion_audit ADD CONSTRAINT reject_test_deletion_audit
            FOREIGN KEY (guest_id) REFERENCES guest_deletion_audit_test_allowed (guest_id)
            DEFERRABLE INITIALLY DEFERRED NOT VALID
            """);
      });
      try {
        var failed = mvc.perform(adminDeletion(admin, csrf, guestId, DELETION_BODY))
            .andExpect(status().isInternalServerError()).andReturn();
        assertThat(failed.getResolvedException()).rootCause().isInstanceOfSatisfying(SQLException.class, failure -> {
          assertThat(failure.getSQLState()).isEqualTo("23503");
          assertThat(failure.getMessage()).contains("reject_test_deletion_audit");
        });
        assertGuestRows(guestId, 1);
        assertThat(readDeletionAudits(guestId)).isEmpty();
        assertStudyStateRetained.run();

        transaction.executeWithoutResult(ignored ->
            jdbcTemplate.update("INSERT INTO guest_deletion_audit_test_allowed (guest_id) VALUES (?)", guestId));
        deleteAfterCheckingUncommittedState(adminDeletion(admin, csrf, guestId, DELETION_BODY),
            guestId, assertStudyStateRetained);

        assertGuestRows(guestId, 0);
        assertGuestRows(otherGuestId, 1);
        assertThat(readDeletionAudits(guestId))
            .containsExactly(tuple(adminId, OperatorRole.ADMIN.name(), guestId, DELETION_REASON, NOW));

        await().alias("커밋 후 두 탭과 구독 정리").atMost(5, SECONDS).untilAsserted(() -> {
          assertThat(tabs).noneMatch(StompSession::isConnected);
          assertThat(stompUsers.getUser(Long.toString(guestId))).isNull();
        });
        assertThat(roomManager.findParticipation(guestId)).isEmpty();
        assertThat(timerStore.find(guestId)).isEmpty();
        assertThat(endReservation.isCancelled()).isTrue();
        assertThat(visitStore.findVisitStartedAt(guestId)).isNull();
        assertThat(visitStore.findVisitByGuestId(guestId)).isZero();
        assertThat(visitStore.pendingWritesGuestIds()).doesNotContain(focusId);
        assertThat(visitStore.findAllRetryIds()).doesNotContain(focusId);
        assertThatThrownBy(() -> visitStore.findDailyFocusByKey(focusId))
            .isInstanceOfSatisfying(ErrorException.class,
                failure -> assertThat(failure.getErrorCode()).isEqualTo(ErrorCode.UNAUTHORIZED));
        mvc.perform(get("/api/v1/timer").secure(true).cookie(cookie)).andExpect(status().isUnauthorized());
      } finally {
        transaction.executeWithoutResult(ignored -> {
          jdbcTemplate.execute("ALTER TABLE guest_deletion_audit DROP CONSTRAINT reject_test_deletion_audit");
          jdbcTemplate.execute("DROP TABLE guest_deletion_audit_test_allowed");
        });
      }
    } finally {
      tabs.stream().filter(StompSession::isConnected).forEach(StompSession::disconnect);
      stomp.stop();
    }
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
        awaitBlockedTransaction("게스트 행 잠금 대기", renewalPid);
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
  @DisplayName("자동 삭제가 잠금을 기다리는 동안 소셜 연동이 커밋되면 자료를 보존한다")
  void schedulerRechecksSocialLinkAfterLockWait() throws Exception {
    long guestId = createGuestWithOwnedRows(LocalDateTime.now().minusDays(1));
    var transaction = new TransactionTemplate(transactionManager);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      Future<?> deletion = transaction.execute(ignored -> {
        int linkingPid = backendPid();
        // 실제 연동과 같은 게스트 행 잠금 안에서 아직 커밋되지 않은 소셜 연결을 만든다.
        assertThat(guestRepository.lockGuestForUpdate(guestId)).contains(guestId);
        assertThat(guestIdentities.insertIfAbsent(guestId, "KAKAO", "https://kauth.kakao.com", "linked-during-expiry"))
            .isTrue();
        Future<?> pending = executor.submit(expirationScheduler::deleteExpiredGuests);
        awaitBlockedTransaction("연동 중인 게스트의 삭제 행 잠금 대기", linkingPid);
        return pending;
      });
      deletion.get(8, SECONDS);
    }

    assertGuestRows(guestId, 1);
    assertThat(deletionService.deleteExpiredGuest(guestId)).isFalse();
    assertThat(guestIdentities.findGuestId("KAKAO", "https://kauth.kakao.com", "linked-during-expiry"))
        .contains(guestId);

    // 명시적 삭제 요청에서는 보관 예외를 적용하지 않고 소셜 연결도 함께 정리한다.
    assertThat(deletionService.deleteGuest(guestId)).isTrue();
    assertGuestRows(guestId, 0);
    assertThat(guestIdentities.findGuestId("KAKAO", "https://kauth.kakao.com", "linked-during-expiry")).isEmpty();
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

  private void deleteAfterCheckingUncommittedState(MockHttpServletRequestBuilder request,
      long guestId, Runnable assertStudyStateRetained) throws Exception {
    try (var executor = Executors.newSingleThreadExecutor()) {
      Future<ResultActions> deletion = new TransactionTemplate(transactionManager).execute(ignored -> {
        int blockerPid = backendPid();
        // 감사의 지연 FK가 참조할 행을 잠가 실제 DELETE 요청을 커밋 직전에 멈춘다.
        assertThat(jdbcTemplate.queryForObject("""
            SELECT guest_id FROM guest_deletion_audit_test_allowed WHERE guest_id = ? FOR UPDATE
            """, Long.class, guestId)).isEqualTo(guestId);
        Future<ResultActions> pendingDeletion = executor.submit(() -> mvc.perform(request));
        awaitBlockedTransaction("삭제 감사 커밋 대기", blockerPid);

        assertThat(pendingDeletion.isDone()).isFalse();
        assertGuestRows(guestId, 1);
        assertThat(readDeletionAudits(guestId)).isEmpty();
        assertStudyStateRetained.run();
        return pendingDeletion;
      });

      deletion.get(8, SECONDS).andExpect(status().isNoContent()).andExpect(content().string(""));
    }
  }

  private MockHttpSession login(String loginId) throws Exception {
    var session = new MockHttpSession();
    var csrf = readCsrf(session);
    var response = mvc.perform(post(ADMIN_AUTH_PATH + "/login").secure(true).session(session)
            .header(csrf.name(), csrf.token()).contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("loginId", loginId, "password", OPERATOR_PASSWORD))))
        .andExpect(status().isNoContent()).andReturn();
    return (MockHttpSession) response.getRequest().getSession(false);
  }

  private CsrfHeader readCsrf(MockHttpSession session) throws Exception {
    var response = mvc.perform(get(ADMIN_AUTH_PATH + "/csrf").secure(true).session(session))
        .andExpect(status().isOk()).andReturn().getResponse();
    var data = objectMapper.readTree(response.getContentAsByteArray()).path("data");
    return new CsrfHeader(data.path("headerName").asString(), data.path("token").asString());
  }

  private MockHttpServletRequestBuilder adminDeletion(MockHttpSession session, long guestId, String body) {
    return delete(ADMIN_DELETION_PATH, guestId).secure(true).session(session)
        .contentType(MediaType.APPLICATION_JSON).content(body);
  }

  private MockHttpServletRequestBuilder adminDeletion(MockHttpSession session, CsrfHeader csrf,
      long guestId, String body) {
    return adminDeletion(session, guestId, body).header(csrf.name(), csrf.token());
  }

  private List<Tuple> readDeletionAudits(long guestId) {
    return jdbcTemplate.query("""
        SELECT actor_operator_id, actor_role, guest_id, reason, created_at
        FROM guest_deletion_audit WHERE guest_id = ?
        """, (row, index) -> tuple(row.getLong(1), row.getString(2), row.getLong(3), row.getString(4),
        row.getObject(5, OffsetDateTime.class).toInstant()), guestId);
  }

  private StompSession openGuestTab(WebSocketStompClient stomp, Cookie cookie) throws Exception {
    var headers = new WebSocketHttpHeaders();
    headers.add(HttpHeaders.COOKIE, cookie.getName() + "=" + cookie.getValue());
    return stomp.connectAsync("ws://127.0.0.1:" + port + "/ws-stomp", headers, new StompHeaders(),
        new StompSessionHandlerAdapter() {}).get(5, SECONDS);
  }

  private void subscribeToRoom(StompSession tab, String roomTopic) {
    tab.subscribe(roomTopic, new StompFrameHandler() {
      @Override
      public Type getPayloadType(StompHeaders headers) {
        return byte[].class;
      }

      @Override
      public void handleFrame(StompHeaders headers, Object payload) {
        // 이 테스트는 구독 등록과 폐기 시점을 확인한다.
      }
    });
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

  private void awaitBlockedTransaction(String description, int blockerPid) {
    await().alias(description).atMost(Duration.ofSeconds(8)).until(() ->
        Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
            SELECT EXISTS (
              SELECT 1 FROM pg_locks WHERE NOT granted AND ? = ANY(pg_blocking_pids(pid))
            )
            """, Boolean.class, blockerPid)));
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

  @TestConfiguration(proxyBeanMethods = false)
  static class DeletionClockConfiguration {

    @Bean
    @Primary
    Clock deletionTestClock() {
      return Clock.fixed(NOW, ZoneOffset.UTC);
    }
  }

  private record CsrfHeader(String name, String token) {
  }

  private record DeletionCases(long pendingInquiryId, long completedInquiryId, long reportId, long pendingFileId,
                               long approvedFileId, long unapprovedFileId) {
  }

  private enum DeletionPath {
    SELF_DELETE,
    ADMIN_DELETE,
    INACTIVITY_EXPIRATION
  }
}
