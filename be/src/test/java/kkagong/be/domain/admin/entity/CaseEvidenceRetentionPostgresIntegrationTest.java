package kkagong.be.domain.admin.entity;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.CaseEvidenceRetentionBuilder;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.Decision;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.inquiry.entity.Inquiry;
import kkagong.be.domain.inquiry.entity.InquiryAttachment;
import kkagong.be.domain.inquiry.enums.InquiryStatus;
import kkagong.be.domain.report.entity.Report;
import kkagong.be.domain.report.enums.ReportResultType;
import kkagong.be.domain.report.enums.ReportStatus;
import kkagong.be.domain.report.enums.ReportType;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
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

  private void assertDecision(CaseEvidenceRetention retention, long adminId, Decision decision, String reason) {
    assertThat(retention.getDecision()).isEqualTo(decision);
    assertThat(retention.getDecidedByOperatorId()).isEqualTo(adminId);
    assertThat(retention.getDecisionReason()).isEqualTo(reason);
    assertThat(retention.getDecidedAt()).isEqualTo(DECIDED_AT);
  }

  private Inquiry persistAssignedInquiry(OperatorAccount manager) {
    var inquiry = Inquiry.builder().guest(persistGuest("문의 작성자")).title("이용 문의").body("문의 원문").build();
    inquiry.assignTo(manager, PROPOSED_AT.minusSeconds(60));
    entityManager.persist(inquiry);
    return inquiry;
  }

  private Report persistAssignedReport(OperatorAccount manager) {
    var target = persistGuest("신고 대상");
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
}
