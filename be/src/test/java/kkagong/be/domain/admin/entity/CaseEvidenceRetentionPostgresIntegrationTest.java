package kkagong.be.domain.admin.entity;

import static kkagong.be.domain.admin.entity.CaseEvidenceAudit.EvidenceType.INQUIRY_ATTACHMENT;
import static kkagong.be.domain.admin.entity.CaseEvidenceAudit.EvidenceType.INQUIRY_ORIGINAL;
import static kkagong.be.domain.admin.entity.CaseEvidenceAudit.EvidenceType.REPORT_ORIGINAL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.CaseEvidenceRetentionBuilder;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.Decision;
import kkagong.be.domain.admin.repository.AdminInquiryQueryRepository;
import kkagong.be.domain.admin.repository.AdminReportQueryRepository;
import kkagong.be.domain.admin.repository.CaseEvidencePurgeRepository;
import kkagong.be.domain.admin.repository.ModerationAuditCleanupRepository;
import kkagong.be.domain.admin.service.AdminDailyFocusService;
import kkagong.be.domain.admin.service.AdminInquiryService;
import kkagong.be.domain.admin.service.AdminReportService;
import kkagong.be.domain.admin.service.CaseEvidencePurgeCandidates;
import kkagong.be.domain.admin.service.CaseEvidencePurgeCandidates.Material;
import kkagong.be.domain.admin.service.CaseEvidencePurgePlanner;
import kkagong.be.domain.admin.service.CaseEvidencePurgeScheduler;
import kkagong.be.domain.admin.service.CaseEvidencePurgeWriter;
import kkagong.be.domain.admin.service.ModerationAuditCleanupScheduler;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.service.GuestDeletionService;
import kkagong.be.domain.inquiry.entity.Inquiry;
import kkagong.be.domain.inquiry.entity.InquiryAttachment;
import kkagong.be.domain.inquiry.enums.InquiryStatus;
import kkagong.be.domain.inquiry.service.S3InquiryAttachmentStorage;
import kkagong.be.domain.report.entity.Report;
import kkagong.be.domain.report.enums.ReportResultType;
import kkagong.be.domain.report.enums.ReportStatus;
import kkagong.be.domain.report.enums.ReportType;
import kkagong.be.global.room.RoomManager;
import org.flywaydb.core.Flyway;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectVersionsRequest;
import software.amazon.awssdk.services.s3.model.ListObjectVersionsResponse;
import software.amazon.awssdk.services.s3.model.ObjectVersion;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.paginators.ListObjectVersionsIterable;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@DataJpaTest(showSql = false, properties = {
    "spring.flyway.enabled=true",
    "spring.jpa.hibernate.ddl-auto=validate",
    "kkagong.inquiry.s3.bucket=case-evidence-test"
})
@AutoConfigureTestDatabase(replace = Replace.NONE)
@Import({GuestDeletionService.class, CaseEvidencePurgePlanner.class, AdminInquiryService.class, AdminReportService.class,
    AdminInquiryQueryRepository.class, AdminReportQueryRepository.class, CaseEvidencePurgeRepository.class,
    CaseEvidencePurgeWriter.class, S3InquiryAttachmentStorage.class, ModerationAuditCleanupRepository.class})
@MockitoBean(types = {AdminDailyFocusService.class, RoomManager.class})
@RecordApplicationEvents
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class CaseEvidenceRetentionPostgresIntegrationTest {

  private static final String SCHEMA = "case_retention_" + UUID.randomUUID().toString().replace("-", "");
  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final Instant PROPOSED_AT = Instant.parse("2026-12-16T02:15:00.123456Z");
  private static final Instant DECIDED_AT = PROPOSED_AT.plus(Duration.ofMinutes(10));
  private static final Instant ANSWERED_AT = PROPOSED_AT.plus(Duration.ofDays(1)).plusSeconds(900);
  private static final Instant RESOLVED_AT = ANSWERED_AT.plus(Duration.ofHours(5));
  private static final Duration RETENTION_PERIOD = Duration.ofDays(90);
  private static final String PROPOSAL_REASON = "사건 판단의 근거로 필요한 자료";
  private static final String APPROVAL_REASON = "처리 근거를 확인할 수 있도록 보관";
  private static final String REJECTION_REASON = "중복된 첨부 자료";

  @PersistenceContext
  private EntityManager entityManager;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private GuestDeletionService guestDeletion;
  @Autowired
  private AdminInquiryService adminInquiries;
  @Autowired
  private AdminReportService adminReports;
  @Autowired
  private ApplicationEvents applicationEvents;
  @Autowired
  private CaseEvidencePurgeRepository purgeRepository;
  @Autowired
  private CaseEvidencePurgeWriter purgeWriter;
  @Autowired
  private S3InquiryAttachmentStorage attachmentStorage;
  @Autowired
  private ModerationAuditCleanupRepository auditCleanup;
  @MockitoBean(name = "inquiryS3Client")
  private S3Client s3;
  @MockitoBean
  private Clock clock;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> jdbcUrl(SCHEMA));
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
  }

  @AfterAll
  static void dropTestSchema() {
    dropSchema(SCHEMA);
  }

  @Test
  @DisplayName("V26에서 V27로 올려도 기존 완료 문의·신고와 문의 첨부가 유지된다")
  void upgradesFromV26AndPreservesExistingEvidence() {
    String upgradeSchema = SCHEMA + "_v26";
    var source = dataSource(upgradeSchema);
    var jdbc = new JdbcTemplate(source);
    var migration = Flyway.configure().dataSource(source).schemas(upgradeSchema);

    try {
      migration.target("26").load().migrate();
      long authorId = insertLegacyGuest(jdbc, "기존 작성자");
      long targetId = insertLegacyGuest(jdbc, "기존 신고 대상");
      long adminId = jdbc.queryForObject("""
          INSERT INTO operator_account (login_id, password_hash, role)
          VALUES ('v26-admin', 'fixture-password-hash', 'ADMIN')
          RETURNING id
          """, Long.class);
      long inquiryId = jdbc.queryForObject("""
          INSERT INTO inquiry (guest_id, assignee_operator_id, status, title, body, public_answer,
              assigned_at, answered_at)
          VALUES (?, ?, 'ANSWERED', '기존 문의', '기존 문의 원문', '확정 답변', ?, ?)
          RETURNING id
          """, Long.class, authorId, adminId, PROPOSED_AT.atOffset(ZoneOffset.UTC),
          ANSWERED_AT.atOffset(ZoneOffset.UTC));
      long reportId = jdbc.queryForObject("""
          INSERT INTO report (reporter_guest_id, target_guest_id, assignee_operator_id, type, status,
              description, occurred_at, target_nickname, result_type, assigned_at, resolved_at)
          VALUES (?, ?, ?, 'BUG_ABUSE', 'RESOLVED', '기존 신고 원문', ?, '기존 신고 대상', 'NO_ACTION', ?, ?)
          RETURNING id
          """, Long.class, authorId, targetId, adminId, PROPOSED_AT.minusSeconds(120).atOffset(ZoneOffset.UTC),
          PROPOSED_AT.atOffset(ZoneOffset.UTC), RESOLVED_AT.atOffset(ZoneOffset.UTC));
      jdbc.update("""
          INSERT INTO inquiry_attachment (inquiry_id, object_key, original_filename, content_type,
              size_bytes, attachment_order)
          VALUES (?, 'inquiries/v26-capture', 'capture.png', 'image/png', 256, 1)
          """, inquiryId);

      String inquiryQuery = "SELECT * FROM inquiry WHERE id = ?";
      String reportQuery = "SELECT * FROM report WHERE id = ?";
      String attachmentQuery = "SELECT * FROM inquiry_attachment WHERE inquiry_id = ? ORDER BY attachment_order";
      var inquiryBefore = jdbc.queryForMap(inquiryQuery, inquiryId);
      var reportBefore = jdbc.queryForMap(reportQuery, reportId);
      var attachmentsBefore = jdbc.queryForList(attachmentQuery, inquiryId);
      assertThat(attachmentsBefore).hasSize(1);

      migration.target("27").load().migrate();

      assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '27'", Boolean.class))
          .isTrue();
      assertThat(jdbc.queryForMap(inquiryQuery, inquiryId)).isEqualTo(inquiryBefore);
      assertThat(jdbc.queryForMap(reportQuery, reportId)).isEqualTo(reportBefore);
      assertThat(jdbc.queryForList(attachmentQuery, inquiryId)).isEqualTo(attachmentsBefore);
      assertThat(jdbc.queryForObject("SELECT count(*) FROM case_evidence_retention", Long.class)).isZero();
    } finally {
      dropSchema(upgradeSchema);
    }
  }

  @Test
  @DisplayName("V27에서 V28로 올리면 기존 사건과 자료가 유지되고 기한이 남은 승인만 감사 이력으로 이관된다")
  void upgradesFromV27AndBackfillsUnexpiredApprovalAudits() {
    String upgradeSchema = SCHEMA + "_v27";
    var source = dataSource(upgradeSchema);
    var legacyJdbc = new JdbcTemplate(source);
    var migration = Flyway.configure().dataSource(source).schemas(upgradeSchema);

    try {
      migration.target("27").load().migrate();
      var cases = insertCompletedCases(legacyJdbc);
      long managerGuestId = insertLegacyGuest(legacyJdbc, "기존 제안 담당");
      long managerId = legacyJdbc.queryForObject("""
          INSERT INTO operator_account (guest_id, role) VALUES (?, 'MANAGER') RETURNING id
          """, Long.class, managerGuestId);
      long rejectedFile = insertCaseAttachment(legacyJdbc, cases.inquiryId(), 1);
      long approvedFile = insertCaseAttachment(legacyJdbc, cases.inquiryId(), 2);
      long expiredFile = insertCaseAttachment(legacyJdbc, cases.inquiryId(), 3);
      var approvedAt = OffsetDateTime.now(ZoneOffset.UTC).minusDays(2).truncatedTo(ChronoUnit.MICROS);
      insertLegacyDecision(legacyJdbc, cases.inquiryId(), null, null, managerId, cases.adminId(),
          Decision.APPROVED, approvedAt);
      insertLegacyDecision(legacyJdbc, null, cases.reportId(), null, managerId, cases.adminId(),
          Decision.APPROVED, approvedAt);
      insertLegacyDecision(legacyJdbc, null, null, approvedFile, managerId, cases.adminId(),
          Decision.APPROVED, approvedAt);
      insertLegacyDecision(legacyJdbc, null, null, rejectedFile, managerId, cases.adminId(),
          Decision.REJECTED, approvedAt);
      insertLegacyDecision(legacyJdbc, null, null, expiredFile, managerId, cases.adminId(),
          Decision.APPROVED, approvedAt.minusYears(2));

      String inquiryQuery = "SELECT * FROM inquiry WHERE id = ?";
      String reportQuery = "SELECT * FROM report WHERE id = ?";
      String attachmentQuery = "SELECT * FROM inquiry_attachment WHERE inquiry_id = ? ORDER BY attachment_order";
      String retentionQuery = "SELECT * FROM case_evidence_retention ORDER BY id";
      var inquiryBefore = legacyJdbc.queryForMap(inquiryQuery, cases.inquiryId());
      var reportBefore = legacyJdbc.queryForMap(reportQuery, cases.reportId());
      var attachmentsBefore = legacyJdbc.queryForList(attachmentQuery, cases.inquiryId());
      var decisionsBefore = legacyJdbc.queryForList(retentionQuery);

      migration.target("28").load().migrate();

      assertThat(legacyJdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '28'", Boolean.class))
          .isTrue();
      assertThat(legacyJdbc.queryForMap(inquiryQuery, cases.inquiryId()))
          .containsAllEntriesOf(inquiryBefore).containsEntry("original_purged_at", null);
      assertThat(legacyJdbc.queryForMap(reportQuery, cases.reportId()))
          .containsAllEntriesOf(reportBefore).containsEntry("original_purged_at", null);
      assertThat(legacyJdbc.queryForList(attachmentQuery, cases.inquiryId())).isEqualTo(attachmentsBefore);
      assertThat(legacyJdbc.queryForList(retentionQuery)).isEqualTo(decisionsBefore);

      // 첨부의 사건 번호는 소속 문의를, 자료 번호는 첨부 자체를 가리킨다.
      Instant createdAt = approvedAt.toInstant();
      Instant expiresAt = approvedAt.plusYears(1).toInstant();
      assertThat(legacyJdbc.query("""
          SELECT evidence_type, case_id, evidence_id, action, actor_operator_id, actor_role, reason, created_at, expires_at
          FROM case_evidence_audit
          """, (row, index) -> tuple(row.getString(1), row.getLong(2), row.getLong(3), row.getString(4),
          row.getLong(5), row.getString(6), row.getString(7), row.getObject(8, OffsetDateTime.class).toInstant(),
          row.getObject(9, OffsetDateTime.class).toInstant())))
          .containsExactlyInAnyOrder(
              tuple("INQUIRY_ORIGINAL", cases.inquiryId(), cases.inquiryId(), "APPROVE", cases.adminId(), "ADMIN",
                  APPROVAL_REASON, createdAt, expiresAt),
              tuple("REPORT_ORIGINAL", cases.reportId(), cases.reportId(), "APPROVE", cases.adminId(), "ADMIN",
                  APPROVAL_REASON, createdAt, expiresAt),
              tuple("INQUIRY_ATTACHMENT", cases.inquiryId(), approvedFile, "APPROVE", cases.adminId(), "ADMIN",
                  APPROVAL_REASON, createdAt, expiresAt));
    } finally {
      dropSchema(upgradeSchema);
    }
  }

  @Test
  @DisplayName("완료 사건의 원문·식별정보와 첨부를 파기해도 사건 메타데이터와 감사 이력은 남는다")
  void preservesCompletedCasesAndAuditWhenEvidenceIsPurged() {
    var fixture = transaction().execute(ignored -> {
      var cases = insertCompletedCases(jdbc);
      long attachmentId = insertCaseAttachment(jdbc, cases.inquiryId(), 1);
      var administrator = entityManager.find(OperatorAccount.class, cases.adminId());
      var approval = proposalBy(persistManager())
          .inquiryAttachment(entityManager.getReference(InquiryAttachment.class, attachmentId)).build();
      assertThat(approval.decide(administrator, true, APPROVAL_REASON, DECIDED_AT)).isTrue();
      long retentionId = persistProposal(approval);
      var audit = CaseEvidenceAudit.approved(approval);
      entityManager.persist(audit);
      return new PurgeFixture(cases, attachmentId, retentionId, audit.getId());
    });
    var cases = fixture.cases();

    assertThatThrownBy(() -> transaction().executeWithoutResult(ignored ->
        jdbc.update("UPDATE inquiry SET body = NULL WHERE id = ?", cases.inquiryId())))
        .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("inquiry_body_not_blank");
    assertThatThrownBy(() -> transaction().executeWithoutResult(ignored ->
        jdbc.update("UPDATE report SET description = NULL WHERE id = ?", cases.reportId())))
        .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("report_other_description_required");

    String inquiryMetadataQuery = """
        SELECT id, status, assignee_operator_id, created_at, assigned_at, answered_at FROM inquiry WHERE id = ?
        """;
    String reportMetadataQuery = """
        SELECT id, status, type, assignee_operator_id, created_at, assigned_at, resolved_at, result_type
        FROM report WHERE id = ?
        """;
    String auditQuery = "SELECT * FROM case_evidence_audit WHERE id = ?";
    var inquiryBefore = jdbc.queryForMap(inquiryMetadataQuery, cases.inquiryId());
    var reportBefore = jdbc.queryForMap(reportMetadataQuery, cases.reportId());
    var auditBefore = jdbc.queryForMap(auditQuery, fixture.auditId());
    var purgedAt = RESOLVED_AT.plus(RETENTION_PERIOD).atOffset(ZoneOffset.UTC);

    transaction().executeWithoutResult(ignored -> {
      assertThat(jdbc.update("DELETE FROM guest WHERE guest_id IN (?, ?)", cases.authorId(), cases.targetGuestId()))
          .isEqualTo(2);
      assertThat(jdbc.update("""
          UPDATE inquiry SET title = NULL, body = NULL, public_answer = NULL, internal_memo = NULL,
              original_purged_at = ? WHERE id = ?
          """, purgedAt, cases.inquiryId())).isEqualTo(1);
      assertThat(jdbc.update("""
          UPDATE report SET description = NULL, room_id = NULL, target_nickname = NULL, public_task_title = NULL,
              internal_review = NULL, public_result = NULL, original_purged_at = ? WHERE id = ?
          """, purgedAt, cases.reportId())).isEqualTo(1);
      assertThat(jdbc.update("DELETE FROM inquiry_attachment WHERE id = ?", fixture.attachmentId())).isEqualTo(1);
    });

    assertThat(jdbc.queryForMap(inquiryMetadataQuery, cases.inquiryId())).isEqualTo(inquiryBefore);
    assertThat(jdbc.queryForMap(reportMetadataQuery, cases.reportId())).isEqualTo(reportBefore);
    assertThat(jdbc.queryForMap("SELECT * FROM inquiry WHERE id = ?", cases.inquiryId()))
        .containsEntry("guest_id", null).containsEntry("title", null).containsEntry("body", null)
        .containsEntry("public_answer", null).containsEntry("internal_memo", null);
    assertThat(jdbc.queryForMap("SELECT * FROM report WHERE id = ?", cases.reportId()))
        .containsEntry("reporter_guest_id", null).containsEntry("target_guest_id", null)
        .containsEntry("description", null).containsEntry("room_id", null).containsEntry("target_nickname", null)
        .containsEntry("public_task_title", null).containsEntry("internal_review", null).containsEntry("public_result", null);
    assertThat(jdbc.queryForObject("SELECT original_purged_at FROM inquiry WHERE id = ?", OffsetDateTime.class,
        cases.inquiryId()).toInstant()).isEqualTo(purgedAt.toInstant());
    assertThat(jdbc.queryForObject("SELECT original_purged_at FROM report WHERE id = ?", OffsetDateTime.class,
        cases.reportId()).toInstant()).isEqualTo(purgedAt.toInstant());
    assertThat(jdbc.queryForObject("SELECT count(*) FROM inquiry_attachment WHERE id = ?", Long.class, fixture.attachmentId()))
        .isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM case_evidence_retention WHERE id = ?", Long.class,
        fixture.retentionId())).isZero();
    assertThat(jdbc.queryForMap(auditQuery, fixture.auditId())).isEqualTo(auditBefore)
        .containsEntry("case_id", cases.inquiryId()).containsEntry("evidence_id", fixture.attachmentId())
        .containsEntry("action", "APPROVE");
  }

  @Test
  @DisplayName("첨부가 없는 자동 파기 감사도 저장되고 보관 기한은 세션 시간대와 무관하게 UTC 기준 1년이다")
  void storesAutomaticPurgeAuditWithUtcCalendarYearExpiration() {
    transaction().executeWithoutResult(ignored -> {
      jdbc.execute("SET LOCAL TIME ZONE 'Asia/Seoul'");
      // UTC 2월 28일 밤은 서울 2월 29일이라 세션 기준으로 연도를 더한 결과와 다르다.
      var createdAt = OffsetDateTime.parse("2024-02-28T23:30:00.123456Z");
      var expiresAt = jdbc.queryForObject("""
          INSERT INTO case_evidence_audit (evidence_type, case_id, evidence_id, action, reason, created_at)
          VALUES ('INQUIRY_ATTACHMENT', 100001, 100002, 'PURGE', '보관 기한 만료', ?)
          RETURNING expires_at
          """, OffsetDateTime.class, createdAt);
      assertThat(expiresAt.toInstant()).isEqualTo(Instant.parse("2025-02-28T23:30:00.123456Z"));
    });
  }

  @Test
  @DisplayName("V30 운영 감사 정리는 UTC 1년 경계에서 만료된 감사 행만 삭제한다")
  void deletesModerationAuditsAtTheirOwnCalendarYearBoundary() {
    assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '30'", Boolean.class))
        .isTrue();
    Instant createdAt = Instant.parse("2024-02-29T02:15:00.123456Z");
    Instant expiresAt = Instant.parse("2025-02-28T02:15:00.123456Z");
    var records = transaction().execute(ignored -> {
      jdbc.execute("SET LOCAL TIME ZONE 'Asia/Seoul'");
      return List.of(
          insertModerationAudits(createdAt.minus(1, ChronoUnit.MICROS)),
          insertModerationAudits(createdAt),
          insertModerationAudits(createdAt.plus(1, ChronoUnit.MICROS)));
    });
    var scheduler = new ModerationAuditCleanupScheduler(auditCleanup, clock);

    // JDBC가 나노초를 반올림하더라도 정확한 만료 시각보다 앞서 지우지 않는다.
    when(clock.instant()).thenReturn(expiresAt.minusNanos(1));
    scheduler.deleteExpiredAudits();

    assertModerationAuditsExist(records.get(0), false);
    assertModerationAuditsExist(records.get(1), true);
    assertModerationAuditsExist(records.get(2), true);

    when(clock.instant()).thenReturn(expiresAt);
    scheduler.deleteExpiredAudits();
    scheduler.deleteExpiredAudits();

    assertModerationAuditsExist(records.get(1), false);
    assertModerationAuditsExist(records.get(2), true);
    for (var record : records) {
      assertThat(jdbc.queryForObject("SELECT type FROM guest_sanction WHERE id = ?", String.class, record.sanctionId()))
          .isEqualTo("SHARED_ROOM_RESTRICTION");
    }
  }

  private ModerationAuditRows insertModerationAudits(Instant createdAt) {
    var timestamp = createdAt.atOffset(ZoneOffset.UTC);
    long sanctionId = jdbc.queryForObject("""
        INSERT INTO guest_sanction (type, applied_at, released_at)
        VALUES ('SHARED_ROOM_RESTRICTION', ?, ?) RETURNING id
        """, Long.class, timestamp, timestamp);
    var sanctionAudits = jdbc.queryForList("""
        INSERT INTO guest_sanction_audit (sanction_id, actor_operator_id, actor_role, action, reason, created_at)
        VALUES (?, 1, 'ADMIN', 'APPLY', '조치 사유', ?), (?, 1, 'ADMIN', 'RELEASE', '해제 사유', ?) RETURNING id
        """, Long.class, sanctionId, timestamp, sanctionId, timestamp);
    long deletionAudit = jdbc.queryForObject("""
        INSERT INTO guest_deletion_audit (actor_operator_id, actor_role, guest_id, reason, created_at)
        VALUES (1, 'ADMIN', 1, '삭제 사유', ?) RETURNING id
        """, Long.class, timestamp);
    long evidenceId = 200_000L + sanctionId;
    var evidenceAudits = jdbc.queryForList("""
        INSERT INTO case_evidence_audit (evidence_type, case_id, evidence_id, action, actor_operator_id, actor_role,
            reason, created_at)
        VALUES ('INQUIRY_ORIGINAL', ?, ?, 'APPROVE', 1, 'ADMIN', '승인 사유', ?),
            ('INQUIRY_ORIGINAL', ?, ?, 'PURGE', NULL, NULL, '파기 사유', ?) RETURNING id
        """, Long.class, evidenceId, evidenceId, timestamp, evidenceId, evidenceId, timestamp);
    return new ModerationAuditRows(sanctionId, sanctionAudits, deletionAudit, evidenceAudits);
  }

  private void assertModerationAuditsExist(ModerationAuditRows audit, boolean expected) {
    assertThat(jdbc.queryForObject("SELECT count(*) FROM guest_sanction_audit WHERE id IN (?, ?)", Long.class,
        audit.sanctionAudits().getFirst(), audit.sanctionAudits().getLast())).isEqualTo(expected ? 2L : 0L);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM guest_deletion_audit WHERE id = ?", Long.class,
        audit.deletionAudit())).isEqualTo(expected ? 1L : 0L);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM case_evidence_audit WHERE id IN (?, ?)", Long.class,
        audit.evidenceAudits().getFirst(), audit.evidenceAudits().getLast())).isEqualTo(expected ? 2L : 0L);
  }

  @Test
  @DisplayName("문의·신고 원문을 승인하고 문의 첨부는 파일마다 승인·반려하며, 종결 시 파기 기한을 기록한다")
  void storesDecisionsAndSetsDeadlinesWhenCasesComplete() {
    var fixture = transaction().execute(ignored -> {
      var manager = persistManager();
      var admin = persistAdmin();
      var inquiry = persistAssignedInquiry(manager);
      var report = persistAssignedReport(manager);
      var firstAttachment = persistAttachment(inquiry, 1);
      var secondAttachment = persistAttachment(inquiry, 2);

      return new Proposals(manager.getOperatorId(), admin.getOperatorId(),
          persistProposal(proposalBy(manager).inquiry(inquiry).build()),
          persistProposal(proposalBy(manager).report(report).build()),
          persistProposal(proposalBy(manager).inquiryAttachment(firstAttachment).build()),
          persistProposal(proposalBy(manager).inquiryAttachment(secondAttachment).build()));
    });

    transaction().executeWithoutResult(ignored -> {
      var originalInquiry = findRetention(fixture.inquiry());
      var originalReport = findRetention(fixture.report());
      var firstFile = findRetention(fixture.firstAttachment());
      var secondFile = findRetention(fixture.secondAttachment());
      var admin = entityManager.find(OperatorAccount.class, fixture.adminId());

      // 별도 트랜잭션에서 제안 정보와 원문·첨부 연결을 DB에서 다시 읽는다.
      assertThat(List.of(originalInquiry, originalReport, firstFile, secondFile)).allSatisfy(retention -> {
        assertThat(retention.getDecision()).isEqualTo(Decision.PROPOSED);
        assertThat(retention.getProposedByOperatorId()).isEqualTo(fixture.managerId());
        assertThat(retention.getProposalReason()).isEqualTo(PROPOSAL_REASON);
        assertThat(retention.getProposedAt()).isEqualTo(PROPOSED_AT);
        assertThat(retention.getDecidedByOperatorId()).isNull();
        assertThat(retention.getDecisionReason()).isNull();
        assertThat(retention.getDecidedAt()).isNull();
        assertThat(retention.getPurgeAt()).isNull();
      });
      assertThat(originalInquiry.getInquiry().getStatus()).isEqualTo(InquiryStatus.IN_PROGRESS);
      assertThat(originalReport.getReport().getStatus()).isEqualTo(ReportStatus.UNDER_REVIEW);
      assertThat(firstFile.getInquiryAttachment().getInquiry().getInquiryId())
          .isEqualTo(originalInquiry.getInquiry().getInquiryId());
      assertThat(secondFile.getInquiryAttachment().getInquiry().getInquiryId())
          .isEqualTo(originalInquiry.getInquiry().getInquiryId());
      assertThat(firstFile.getInquiryAttachment().getAttachmentOrder()).isEqualTo(1);
      assertThat(secondFile.getInquiryAttachment().getAttachmentOrder()).isEqualTo(2);

      assertThat(originalInquiry.decide(admin, true, APPROVAL_REASON, DECIDED_AT)).isTrue();
      assertThat(originalReport.decide(admin, true, APPROVAL_REASON, DECIDED_AT)).isTrue();
      assertThat(firstFile.decide(admin, true, APPROVAL_REASON, DECIDED_AT)).isTrue();
      assertThat(secondFile.decide(admin, false, REJECTION_REASON, DECIDED_AT)).isTrue();
    });

    transaction().executeWithoutResult(ignored -> {
      var originalInquiry = findRetention(fixture.inquiry());
      var originalReport = findRetention(fixture.report());
      var firstFile = findRetention(fixture.firstAttachment());
      var secondFile = findRetention(fixture.secondAttachment());
      var approved = List.of(originalInquiry, originalReport, firstFile);
      approved.forEach(retention -> {
        assertDecision(retention, fixture.adminId(), Decision.APPROVED, APPROVAL_REASON);
        assertThat(retention.getPurgeAt()).isNull();
      });
      assertDecision(secondFile, fixture.adminId(), Decision.REJECTED, REJECTION_REASON);
      assertThat(secondFile.getPurgeAt()).isNull();

      // 승인 시각과 다른 완료 시각으로 사건을 종결한 뒤 자료별 파기 기한을 기록한다.
      var inquiry = originalInquiry.getInquiry();
      inquiry.saveAnswerDraft(inquiry.getAssignee(), "문의에 대한 답변");
      inquiry.confirmAnswer(inquiry.getAssignee(), ANSWERED_AT);
      var report = originalReport.getReport();
      report.resolve(report.getAssignee(), ReportResultType.NO_ACTION, RESOLVED_AT, () -> false);
      approved.forEach(CaseEvidenceRetention::recordPurgeDeadlineAfterCompletion);
      secondFile.recordPurgeDeadlineAfterCompletion();
    });

    transaction().executeWithoutResult(ignored -> {
      var originalInquiry = findRetention(fixture.inquiry());
      var originalReport = findRetention(fixture.report());
      assertThat(originalInquiry.getInquiry().getAnsweredAt()).isEqualTo(ANSWERED_AT);
      assertThat(originalReport.getReport().getResolvedAt()).isEqualTo(RESOLVED_AT);
      assertThat(originalInquiry.getPurgeAt()).isEqualTo(ANSWERED_AT.plus(RETENTION_PERIOD));
      assertThat(originalReport.getPurgeAt()).isEqualTo(RESOLVED_AT.plus(RETENTION_PERIOD));
      assertThat(findRetention(fixture.firstAttachment()).getPurgeAt()).isEqualTo(ANSWERED_AT.plus(RETENTION_PERIOD));
      assertThat(findRetention(fixture.secondAttachment()).getPurgeAt()).isNull();
    });
  }

  @Test
  @DisplayName("완료된 신고를 나중에 보관 승인하면 기존 완료 시각을 기준으로 파기 기한을 저장한다")
  void usesOriginalResolutionTimeWhenApprovalFollowsCompletion() {
    Instant approvedAt = RESOLVED_AT.plus(Duration.ofDays(10));
    long retentionId = transaction().execute(ignored -> {
      var manager = persistManager();
      var admin = persistAdmin();
      var report = persistAssignedReport(manager);
      report.resolve(manager, ReportResultType.NO_ACTION, RESOLVED_AT, () -> false);

      var retention = proposalBy(manager).report(report).build();
      assertThat(retention.decide(admin, true, APPROVAL_REASON, approvedAt)).isTrue();
      return persistProposal(retention);
    });

    transaction().executeWithoutResult(ignored -> {
      var persisted = findRetention(retentionId);
      assertThat(persisted.getDecision()).isEqualTo(Decision.APPROVED);
      assertThat(persisted.getDecidedAt()).isEqualTo(approvedAt);
      assertThat(persisted.getPurgeAt()).isEqualTo(RESOLVED_AT.plus(RETENTION_PERIOD));
    });
  }

  @Test
  @DisplayName("계정 삭제 시 진행 중인 사건은 유지하고 종결 시점에 원문과 첨부의 파기 대상을 판정한다")
  void classifiesEvidenceWhenCasesCompleteAfterGuestDeletion() {
    var cases = persistCasesForPurge(Decision.PROPOSED);
    when(clock.instant()).thenReturn(DECIDED_AT.plusSeconds(60));

    assertThat(guestDeletion.deleteGuest(cases.guestId())).isTrue();

    // 같은 게스트가 문의 작성자이자 신고 대상이다. 게스트 참조만 빠지고 사건과 자료는 그대로 남는다.
    assertThat(jdbc.queryForMap("SELECT guest_id, status, body FROM inquiry WHERE id = ?", cases.inquiryId()))
        .containsEntry("guest_id", null).containsEntry("status", "IN_PROGRESS").containsEntry("body", "문의 원문");
    assertThat(jdbc.queryForMap("SELECT target_guest_id, status, description FROM report WHERE id = ?", cases.reportId()))
        .containsEntry("target_guest_id", null).containsEntry("status", "UNDER_REVIEW")
        .containsEntry("description", "신고 원문");
    assertThat(jdbc.queryForList("SELECT id FROM inquiry_attachment WHERE inquiry_id = ?", Long.class, cases.inquiryId()))
        .containsExactlyInAnyOrder(cases.approvedFileId(), cases.rejectedFileId(), cases.unreviewedFileId());
    assertThat(attachmentPurgeAt(cases.approvedFileId())).isNull();
    assertThat(purgeCandidates()).isEmpty();

    completeCases(cases);

    assertThat(jdbc.queryForObject("SELECT status FROM inquiry WHERE id = ?", String.class, cases.inquiryId()))
        .isEqualTo("ANSWERED");
    assertThat(jdbc.queryForObject("SELECT status FROM report WHERE id = ?", String.class, cases.reportId()))
        .isEqualTo("RESOLVED");
    assertThat(attachmentPurgeAt(cases.approvedFileId()).toInstant()).isEqualTo(ANSWERED_AT.plus(RETENTION_PERIOD));
    assertThat(attachmentPurgeAt(cases.rejectedFileId())).isNull();
    assertThat(purgeCandidates()).containsExactlyInAnyOrder(
        new Material(INQUIRY_ORIGINAL, cases.inquiryId(), cases.inquiryId()),
        new Material(INQUIRY_ATTACHMENT, cases.inquiryId(), cases.rejectedFileId()),
        new Material(INQUIRY_ATTACHMENT, cases.inquiryId(), cases.unreviewedFileId()),
        new Material(REPORT_ORIGINAL, cases.reportId(), cases.reportId()));
  }

  @ParameterizedTest(name = "파기 기한 기준 {0} 마이크로초에 계정 삭제")
  @ValueSource(longs = {-1L, 0L})
  @DisplayName("이미 종결된 사건은 승인 자료도 정확히 파기 기한부터 파기 대상으로 판정한다")
  void classifiesCompletedCasesAtRetentionBoundary(long microsFromPurgeAt) {
    var cases = persistCasesForPurge(Decision.APPROVED);
    completeCases(cases);
    assertThat(purgeCandidates()).isEmpty();

    Instant purgeAt = ANSWERED_AT.plus(RETENTION_PERIOD);
    assertThat(attachmentPurgeAt(cases.approvedFileId()).toInstant()).isEqualTo(purgeAt);
    when(clock.instant()).thenReturn(purgeAt.plus(microsFromPurgeAt, ChronoUnit.MICROS));

    assertThat(guestDeletion.deleteGuest(cases.guestId())).isTrue();

    // 반려·미승인 파일은 언제나 파기 대상이고, 승인된 원문·파일은 기한 도달 시에만 추가된다.
    var expected = new ArrayList<>(List.of(
        new Material(INQUIRY_ATTACHMENT, cases.inquiryId(), cases.rejectedFileId()),
        new Material(INQUIRY_ATTACHMENT, cases.inquiryId(), cases.unreviewedFileId())));
    if (microsFromPurgeAt == 0L) {
      expected.add(new Material(INQUIRY_ORIGINAL, cases.inquiryId(), cases.inquiryId()));
      expected.add(new Material(INQUIRY_ATTACHMENT, cases.inquiryId(), cases.approvedFileId()));
      expected.add(new Material(REPORT_ORIGINAL, cases.reportId(), cases.reportId()));
    }
    assertThat(purgeCandidates()).containsExactlyInAnyOrderElementsOf(expected);
  }

  @Test
  @DisplayName("V29에서 확정된 원문 파기는 사건 정보와 기존 승인 감사 이력을 보존한다")
  void purgesOriginalsAndPreservesCaseMetadataAndAudit() {
    assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '29'", Boolean.class))
        .isTrue();
    var fixture = transaction().execute(ignored -> {
      var cases = insertCompletedCases(jdbc);
      var inquiry = entityManager.getReference(Inquiry.class, cases.inquiryId());
      var approval = proposalBy(persistManager()).inquiry(inquiry).build();
      approval.decide(entityManager.getReference(OperatorAccount.class, cases.adminId()), true,
          APPROVAL_REASON, DECIDED_AT);
      persistProposal(approval);
      var audit = CaseEvidenceAudit.approved(approval);
      entityManager.persist(audit);
      return Map.entry(cases, audit.getId());
    });
    var cases = fixture.getKey();
    Instant now = RESOLVED_AT.plus(RETENTION_PERIOD);
    when(clock.instant()).thenReturn(now);
    assertThat(guestDeletion.deleteGuest(cases.authorId())).isTrue();
    var inquiryBefore = jdbc.queryForMap("SELECT * FROM inquiry WHERE id = ?", cases.inquiryId());
    var reportBefore = jdbc.queryForMap("SELECT * FROM report WHERE id = ?", cases.reportId());
    String auditQuery = "SELECT * FROM case_evidence_audit WHERE id = ?";
    var approvalBefore = jdbc.queryForMap(auditQuery, fixture.getValue());
    var inquiry = new Material(INQUIRY_ORIGINAL, cases.inquiryId(), cases.inquiryId());
    var report = new Material(REPORT_ORIGINAL, cases.reportId(), cases.reportId());
    assertThat(purgeCandidates()).containsExactlyInAnyOrder(inquiry, report);

    purgeWriter.purgeInquiryOriginal(inquiry);
    purgeWriter.purgeReportOriginal(report);
    purgeWriter.purgeInquiryOriginal(inquiry);
    purgeWriter.purgeReportOriginal(report);

    // 전체 행을 비교해 파기하는 필드 외에 사건 번호·상태·담당자·처리 시각이 바뀌지 않았는지 확인한다.
    List.of("title", "body", "public_answer", "internal_memo").forEach(field -> inquiryBefore.put(field, null));
    inquiryBefore.put("original_purged_at", Timestamp.from(now));
    List.of("description", "room_id", "target_nickname", "public_task_title", "internal_review", "public_result")
        .forEach(field -> reportBefore.put(field, null));
    reportBefore.put("original_purged_at", Timestamp.from(now));
    assertThat(jdbc.queryForMap("SELECT * FROM inquiry WHERE id = ?", cases.inquiryId())).isEqualTo(inquiryBefore);
    assertThat(jdbc.queryForMap("SELECT * FROM report WHERE id = ?", cases.reportId())).isEqualTo(reportBefore);
    assertThat(jdbc.queryForMap(auditQuery, fixture.getValue())).isEqualTo(approvalBefore);
    assertPurgeAudit(inquiry, now);
    assertPurgeAudit(report, now);
  }

  @Test
  @DisplayName("S3 삭제 실패 시 첨부와 재시도 상태가 유지되고 삭제 성공 뒤에만 DB 행과 감사가 반영된다")
  void retriesFailedS3PurgeBeforeDeletingAttachmentRow() {
    var cases = persistCasesForPurge(Decision.APPROVED);
    // 같은 클래스의 기존 사례보다 먼저 종결해 이번 스케줄러 실행 범위를 이번 사례로 제한한다.
    Instant completedAt = ANSWERED_AT.minusSeconds(60);
    completeCases(cases, completedAt);
    Instant now = completedAt.plusSeconds(10);
    when(clock.instant()).thenReturn(now);
    assertThat(guestDeletion.deleteGuest(cases.guestId())).isTrue();

    long failedId = cases.rejectedFileId();
    String failedKey = (String) attachmentRow(failedId).get("object_key");
    String approvedKey = (String) attachmentRow(cases.approvedFileId()).get("object_key");
    var failed = new Material(INQUIRY_ATTACHMENT, cases.inquiryId(), failedId);
    when(s3.listObjectVersionsPaginator(any(ListObjectVersionsRequest.class)))
        .thenAnswer(call -> new ListObjectVersionsIterable(s3, call.getArgument(0)));
    when(s3.listObjectVersions(any(ListObjectVersionsRequest.class))).thenAnswer(call -> {
      ListObjectVersionsRequest request = call.getArgument(0);
      return ListObjectVersionsResponse.builder().versions(
          ObjectVersion.builder().key(request.prefix()).versionId("stored-version").build(),
          ObjectVersion.builder().key(request.prefix() + "-other").versionId("other-version").build()).build();
    });
    var deleted = DeleteObjectResponse.builder().build();
    when(s3.deleteObject(any(DeleteObjectRequest.class))).thenReturn(deleted);
    when(s3.deleteObject(argThat((DeleteObjectRequest request) -> request != null && failedKey.equals(request.key()))))
        .thenThrow(S3Exception.builder().statusCode(503).message("temporary object deletion failure").build())
        .thenAnswer(call -> {
          assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
          assertThat(attachmentRow(failedId).get("purge_started_at")).isNotNull();
          return deleted;
        });
    var purgeScheduler = new CaseEvidencePurgeScheduler(purgeRepository, purgeWriter, attachmentStorage,
        mock(TaskScheduler.class), clock);

    purgeScheduler.purgeDueEvidence();

    assertThat(attachmentRow(failedId)).containsEntry("object_key", failedKey)
        .containsEntry("purge_started_at", Timestamp.from(now));
    assertThat(purgeAudits(failed)).isEmpty();
    assertThat(attachmentExists(cases.unreviewedFileId())).isFalse();
    assertThat(attachmentExists(cases.approvedFileId())).isTrue();

    Instant retriedAt = now.plusSeconds(60);
    when(clock.instant()).thenReturn(retriedAt);
    purgeScheduler.purgeDueEvidence();
    purgeScheduler.purgeDueEvidence();

    assertThat(attachmentExists(failedId)).isFalse();
    assertPurgeAudit(failed, retriedAt);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM case_evidence_retention WHERE inquiry_attachment_id = ?",
        Long.class, failedId)).isZero();
    assertThat(attachmentExists(cases.approvedFileId())).isTrue();
    verify(s3, times(2)).deleteObject(argThat((DeleteObjectRequest request) -> request != null
        && failedKey.equals(request.key()) && "stored-version".equals(request.versionId())));
    verify(s3, never()).deleteObject(argThat((DeleteObjectRequest request) -> request != null
        && (approvedKey.equals(request.key()) || "other-version".equals(request.versionId()))));
  }

  private Map<String, Object> attachmentRow(long attachmentId) {
    return jdbc.queryForMap("SELECT * FROM inquiry_attachment WHERE id = ?", attachmentId);
  }

  private boolean attachmentExists(long attachmentId) {
    return jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM inquiry_attachment WHERE id = ?)", Boolean.class,
        attachmentId);
  }

  private List<Map<String, Object>> purgeAudits(Material material) {
    return jdbc.queryForList("""
        SELECT case_id, actor_operator_id, actor_role, reason, created_at, expires_at FROM case_evidence_audit
        WHERE evidence_type = ? AND evidence_id = ? AND action = 'PURGE'
        """, material.type().name(), material.evidenceId());
  }

  private void assertPurgeAudit(Material material, Instant purgedAt) {
    var createdAt = purgedAt.atOffset(ZoneOffset.UTC);
    assertThat(purgeAudits(material)).singleElement().satisfies(audit -> {
      assertThat(audit).containsEntry("case_id", material.caseId()).containsEntry("actor_operator_id", null)
          .containsEntry("actor_role", null).containsEntry("created_at", Timestamp.from(purgedAt))
          .containsEntry("expires_at", Timestamp.from(createdAt.plusYears(1).toInstant()));
      assertThat((String) audit.get("reason")).isNotBlank();
    });
  }

  private CasesForPurge persistCasesForPurge(Decision originalDecision) {
    return transaction().execute(ignored -> {
      var guest = persistGuest("삭제할 게스트");
      var manager = persistManager();
      var admin = persistAdmin();
      var inquiry = persistAssignedInquiry(manager, guest);
      var report = persistAssignedReport(manager, guest);
      inquiry.saveAnswerDraft(manager, "문의에 대한 답변");

      var approvedFile = persistAttachment(inquiry, 1);
      var rejectedFile = persistAttachment(inquiry, 2);
      var unreviewedFile = persistAttachment(inquiry, 3);
      persistDecision(proposalBy(manager).inquiry(inquiry).build(), admin, originalDecision);
      persistDecision(proposalBy(manager).report(report).build(), admin, originalDecision);
      persistDecision(proposalBy(manager).inquiryAttachment(approvedFile).build(), admin, Decision.APPROVED);
      persistDecision(proposalBy(manager).inquiryAttachment(rejectedFile).build(), admin, Decision.REJECTED);

      return new CasesForPurge(guest.getGuestId(), manager.getOperatorId(), manager.getSessionVersion(),
          inquiry.getInquiryId(), report.getReportId(), approvedFile.getAttachmentId(), rejectedFile.getAttachmentId(),
          unreviewedFile.getAttachmentId());
    });
  }

  private void persistDecision(CaseEvidenceRetention retention, OperatorAccount admin, Decision decision) {
    if (decision != Decision.PROPOSED) {
      boolean approve = decision == Decision.APPROVED;
      retention.decide(admin, approve, approve ? APPROVAL_REASON : REJECTION_REASON, DECIDED_AT);
    }
    persistProposal(retention);
  }

  private void completeCases(CasesForPurge cases) {
    completeCases(cases, ANSWERED_AT);
  }

  private void completeCases(CasesForPurge cases, Instant completedAt) {
    // 두 사건의 보관 만료 시각을 같은 경계에서 검증할 수 있게 완료 시각을 맞춘다.
    when(clock.instant()).thenReturn(completedAt);
    adminInquiries.confirmAnswer(cases.inquiryId(), cases.managerId(), cases.sessionVersion());
    adminReports.resolve(cases.reportId(), cases.managerId(), cases.sessionVersion(), ReportResultType.NO_ACTION);
  }

  private OffsetDateTime attachmentPurgeAt(long attachmentId) {
    return jdbc.queryForObject("SELECT purge_at FROM case_evidence_retention WHERE inquiry_attachment_id = ?",
        OffsetDateTime.class, attachmentId);
  }

  private List<Material> purgeCandidates() {
    return applicationEvents.stream(CaseEvidencePurgeCandidates.class).flatMap(event -> event.materials().stream())
        .toList();
  }

  private void assertDecision(CaseEvidenceRetention retention, long adminId, Decision decision, String reason) {
    assertThat(retention.getDecision()).isEqualTo(decision);
    assertThat(retention.getDecidedByOperatorId()).isEqualTo(adminId);
    assertThat(retention.getDecisionReason()).isEqualTo(reason);
    assertThat(retention.getDecidedAt()).isEqualTo(DECIDED_AT);
  }

  private Inquiry persistAssignedInquiry(OperatorAccount manager) {
    return persistAssignedInquiry(manager, persistGuest("문의 작성자"));
  }

  private Inquiry persistAssignedInquiry(OperatorAccount manager, Guest author) {
    var inquiry = Inquiry.builder().guest(author).title("이용 문의").body("문의 원문").build();
    inquiry.assignTo(manager, PROPOSED_AT.minusSeconds(60));
    entityManager.persist(inquiry);
    return inquiry;
  }

  private Report persistAssignedReport(OperatorAccount manager) {
    return persistAssignedReport(manager, persistGuest("신고 대상"));
  }

  private Report persistAssignedReport(OperatorAccount manager, Guest target) {
    var report = Report.builder()
        .reporter(persistGuest("신고자"))
        .target(target)
        .type(ReportType.BUG_ABUSE)
        .description("신고 원문")
        .occurredAt(PROPOSED_AT.minusSeconds(120))
        .targetNickname(target.getNickname())
        .build();
    report.assignTo(manager, PROPOSED_AT.minusSeconds(60));
    entityManager.persist(report);
    return report;
  }

  private InquiryAttachment persistAttachment(Inquiry inquiry, int order) {
    var attachment = InquiryAttachment.builder()
        .inquiry(inquiry)
        .objectKey("inquiries/" + inquiry.getInquiryId() + "/capture-" + order)
        .originalFilename("capture-" + order + ".png")
        .contentType("image/png")
        .sizeBytes(256)
        .attachmentOrder(order)
        .build();
    entityManager.persist(attachment);
    return attachment;
  }

  private OperatorAccount persistManager() {
    var manager = OperatorAccount.createManager(persistGuest("담당 매니저").getGuestId());
    entityManager.persist(manager);
    return manager;
  }

  private OperatorAccount persistAdmin() {
    var admin = OperatorAccount.createInitialAdmin("retention-" + UUID.randomUUID(), "fixture-password-hash");
    entityManager.persist(admin);
    return admin;
  }

  private Guest persistGuest(String nickname) {
    var guest = Guest.create(null, nickname, null);
    guest.assignToken(UUID.randomUUID().toString());
    entityManager.persist(guest);
    return guest;
  }

  private CaseEvidenceRetentionBuilder proposalBy(OperatorAccount manager) {
    return CaseEvidenceRetention.builder()
        .proposedByOperatorId(manager.getOperatorId())
        .proposalReason(PROPOSAL_REASON)
        .proposedAt(PROPOSED_AT);
  }

  private long persistProposal(CaseEvidenceRetention retention) {
    entityManager.persist(retention);
    return retention.getRetentionId();
  }

  private CaseEvidenceRetention findRetention(long retentionId) {
    return entityManager.find(CaseEvidenceRetention.class, retentionId);
  }

  private TransactionTemplate transaction() {
    return new TransactionTemplate(transactionManager);
  }

  private static CompletedCases insertCompletedCases(JdbcTemplate jdbc) {
    long authorId = insertLegacyGuest(jdbc, "완료 문의 작성자");
    long targetGuestId = insertLegacyGuest(jdbc, "완료 신고 대상");
    long adminId = jdbc.queryForObject("""
        INSERT INTO operator_account (login_id, password_hash, role)
        VALUES (?, 'fixture-password-hash', 'ADMIN') RETURNING id
        """, Long.class, "case-evidence-admin-" + UUID.randomUUID());
    var assignedAt = PROPOSED_AT.atOffset(ZoneOffset.UTC);
    long inquiryId = jdbc.queryForObject("""
        INSERT INTO inquiry (guest_id, assignee_operator_id, status, title, body, public_answer, internal_memo,
            assigned_at, answered_at)
        VALUES (?, ?, 'ANSWERED', '기존 문의', '기존 문의 원문', '확정 답변', '운영 메모', ?, ?) RETURNING id
        """, Long.class, authorId, adminId, assignedAt, ANSWERED_AT.atOffset(ZoneOffset.UTC));
    long reportId = jdbc.queryForObject("""
        INSERT INTO report (reporter_guest_id, target_guest_id, assignee_operator_id, type, status, description,
            occurred_at, room_id, target_nickname, public_task_title, internal_review, public_result,
            result_type, assigned_at, resolved_at)
        VALUES (?, ?, ?, 'OTHER', 'RESOLVED', '기존 신고 원문', ?, 42, '기존 닉네임', '공개 작업', '내부 판단',
            '공개 결과', 'NO_ACTION', ?, ?) RETURNING id
        """, Long.class, authorId, targetGuestId, adminId, assignedAt.minusMinutes(2), assignedAt,
        RESOLVED_AT.atOffset(ZoneOffset.UTC));
    return new CompletedCases(inquiryId, reportId, authorId, targetGuestId, adminId);
  }

  private static long insertCaseAttachment(JdbcTemplate jdbc, long inquiryId, int order) {
    return jdbc.queryForObject("""
        INSERT INTO inquiry_attachment (inquiry_id, object_key, original_filename, content_type, size_bytes, attachment_order)
        VALUES (?, ?, 'capture.png', 'image/png', 256, ?) RETURNING id
        """, Long.class, inquiryId, "inquiries/v28-" + inquiryId + "-" + order, order);
  }

  private static void insertLegacyDecision(JdbcTemplate jdbc, Long inquiryId, Long reportId, Long attachmentId,
      long managerId, long adminId, Decision decision, OffsetDateTime decidedAt) {
    String reason = decision == Decision.APPROVED ? APPROVAL_REASON : REJECTION_REASON;
    jdbc.update("""
        INSERT INTO case_evidence_retention (inquiry_id, report_id, inquiry_attachment_id, proposed_by_operator_id,
            proposal_reason, proposed_at, decision, decided_by_operator_id, decision_reason, decided_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """, inquiryId, reportId, attachmentId, managerId, PROPOSAL_REASON, decidedAt.minusMinutes(10),
        decision.name(), adminId, reason, decidedAt);
  }

  private static long insertLegacyGuest(JdbcTemplate jdbc, String nickname) {
    var seenAt = PROPOSED_AT.atOffset(ZoneOffset.UTC);
    return jdbc.queryForObject("""
        INSERT INTO guest (auth_token_hash, nickname, character_type, drink_type, last_seen_at, expires_at)
        VALUES (?, ?, 'Default_Male', 'Americano_ICE', ?, ?)
        RETURNING guest_id
        """, Long.class, UUID.randomUUID().toString(), nickname, seenAt, seenAt.plusDays(30));
  }

  private static String jdbcUrl(String schema) {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + schema;
  }

  private static DriverManagerDataSource dataSource(String schema) {
    return new DriverManagerDataSource(jdbcUrl(schema), POSTGRES_USER, POSTGRES_PASSWORD);
  }

  private static void dropSchema(String schema) {
    new JdbcTemplate(dataSource(schema)).execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
  }

  private record Proposals(long managerId, long adminId, long inquiry, long report, long firstAttachment,
                           long secondAttachment) {
  }

  private record CompletedCases(long inquiryId, long reportId, long authorId, long targetGuestId, long adminId) {
  }

  private record PurgeFixture(CompletedCases cases, long attachmentId, long retentionId, long auditId) {
  }

  private record CasesForPurge(long guestId, long managerId, long sessionVersion, long inquiryId, long reportId,
                               long approvedFileId, long rejectedFileId, long unreviewedFileId) {
  }

  private record ModerationAuditRows(long sanctionId, List<Long> sanctionAudits, long deletionAudit,
                                     List<Long> evidenceAudits) {
  }
}
