package kkagong.be.domain.report.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.service.GuestDeletionService;
import kkagong.be.domain.report.enums.ReportStatus;
import kkagong.be.domain.report.enums.ReportType;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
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
class ReportPostgresIntegrationTest {

  private static final String SCHEMA = "report_test_" + UUID.randomUUID().toString().replace("-", "");
  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final Instant OCCURRED_AT = Instant.parse("2026-12-15T10:20:30Z");
  private static final long ROOM_ID = 7L;
  private static final String TARGET_NICKNAME = "신고 당시 닉네임";
  private static final String PUBLIC_TASK_TITLE = "신고 당시 공개 작업명";
  private static final String EVIDENCE_FILENAME = "공개 작업명.png";

  @PersistenceContext
  private EntityManager entityManager;

  @Autowired
  private GuestDeletionService guestDeletionService;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", ReportPostgresIntegrationTest::jdbcUrl);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
  }

  @AfterAll
  static void dropTestSchema() {
    var cleanup = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @ParameterizedTest
  @EnumSource(ReportType.class)
  @DisplayName("신고 유형 6종은 각각 RECEIVED 상태로 저장된다")
  void persistsEachReportTypeAsReceived(ReportType type) {
    String description = type == ReportType.OTHER ? "그 외 상세 설명" : null;
    long reportId = transaction().execute(ignored -> persistReport(type, description).getReportId());

    transaction().executeWithoutResult(ignored -> {
      var report = entityManager.find(Report.class, reportId);
      assertThat(report.getType()).isEqualTo(type);
      assertThat(report.getStatus()).isEqualTo(ReportStatus.RECEIVED);
      assertThat(report.getDescription()).isEqualTo(description);
      assertThat(report.getOccurredAt()).isEqualTo(OCCURRED_AT);
      assertThat(report.getAssignee()).isNull();
    });
  }

  @Test
  @DisplayName("V24를 적용한 DB에 상태 없이 삽입하면 RECEIVED를 사용한다")
  void insertsReportWithReceivedDefault() {
    assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '24'", Boolean.class))
        .isTrue();
    assertThat(insertReport(ReportType.OFFENSIVE_BEHAVIOR.name(), null)).isEqualTo(ReportStatus.RECEIVED.name());
  }

  @Test
  @DisplayName("V24의 신고 유형 제약은 지원하지 않는 값을 거부한다")
  void rejectsUnsupportedReportTypeInDatabase() {
    assertThatThrownBy(() -> insertReport("UNSUPPORTED", "신고 설명"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("report_type");
  }

  @ParameterizedTest(name = "입력 {index}")
  @NullAndEmptySource
  @ValueSource(strings = {" \t\n", "\u3000"})
  @DisplayName("OTHER의 상세 설명 누락과 공백을 엔티티와 DB에서 거부한다")
  void rejectsOtherReportWithoutDescription(String description) {
    assertThatThrownBy(() -> transaction().executeWithoutResult(ignored -> persistReport(ReportType.OTHER, description)))
        .isInstanceOfSatisfying(ErrorException.class, exception ->
            assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.INVALID_REQUEST));
    assertThatThrownBy(() -> insertReport(ReportType.OTHER.name(), description))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("report_other_description_required");
  }

  @Test
  @DisplayName("대상 닉네임을 변경해도 신고 당시 방·닉네임·공개 작업명과 첨부 객체 키를 유지한다")
  void preservesSnapshotAndEvidenceAfterTargetRename() {
    var fixture = createReportWithEvidence();
    String changedNickname = "변경된 닉네임";

    transaction().executeWithoutResult(ignored ->
        entityManager.find(Guest.class, fixture.targetId()).changeNickname(changedNickname));

    assertThat(jdbc.queryForObject("SELECT nickname FROM guest WHERE guest_id = ?", String.class, fixture.targetId()))
        .isEqualTo(changedNickname);
    assertSnapshotAndEvidence(fixture, fixture.reporterId(), fixture.targetId());
  }

  @Test
  @DisplayName("신고자를 삭제하면 신고자 참조가 null이 되고 사건 정보와 증거 첨부가 유지된다")
  void preservesSnapshotAndEvidenceAfterReporterDeletion() {
    var fixture = createReportWithEvidence();

    assertThat(guestDeletionService.deleteGuest(fixture.reporterId())).isTrue();

    assertSnapshotAndEvidence(fixture, null, fixture.targetId());
  }

  @Test
  @DisplayName("신고 대상을 삭제하면 대상 참조가 null이 되고 사건 정보와 증거 첨부가 유지된다")
  void preservesSnapshotAndEvidenceAfterTargetDeletion() {
    var fixture = createReportWithEvidence();

    assertThat(guestDeletionService.deleteGuest(fixture.targetId())).isTrue();

    assertSnapshotAndEvidence(fixture, fixture.reporterId(), null);
  }

  private Report persistReport(ReportType type, String description) {
    var reporter = persistGuest("신고자");
    var target = persistGuest(TARGET_NICKNAME);
    var report = Report.builder()
        .reporter(reporter)
        .target(target)
        .type(type)
        .description(description)
        .occurredAt(OCCURRED_AT)
        .roomId(ROOM_ID)
        .targetNickname(target.getNickname())
        .publicTaskTitle(PUBLIC_TASK_TITLE)
        .build();
    entityManager.persist(report);
    return report;
  }

  private Guest persistGuest(String nickname) {
    var guest = Guest.create(null, nickname, null);
    guest.assignToken(UUID.randomUUID().toString());
    entityManager.persist(guest);
    return guest;
  }

  private String insertReport(String type, String description) {
    return transaction().execute(ignored -> {
      var reporter = persistGuest("신고자");
      var target = persistGuest(TARGET_NICKNAME);
      // JDBC 삽입이 참조할 게스트 행을 같은 트랜잭션에서 먼저 반영한다.
      entityManager.flush();
      return jdbc.queryForObject("""
          INSERT INTO report (reporter_guest_id, target_guest_id, type, description, occurred_at, target_nickname)
          VALUES (?, ?, ?, ?, ?, ?)
          RETURNING status
          """, String.class, reporter.getGuestId(), target.getGuestId(), type, description,
          OCCURRED_AT.atOffset(ZoneOffset.UTC), target.getNickname());
    });
  }

  private ReportWithEvidence createReportWithEvidence() {
    return transaction().execute(ignored -> {
      var report = persistReport(ReportType.INAPPROPRIATE_TASK_TITLE, null);
      String objectKey = "reports/" + report.getReportId() + "/capture.png";
      entityManager.persist(ReportAttachment.builder()
          .report(report)
          .objectKey(objectKey)
          .originalFilename(EVIDENCE_FILENAME)
          .contentType("image/png")
          .sizeBytes(1024L)
          .attachmentOrder(1)
          .build());
      return new ReportWithEvidence(report.getReportId(), report.getReporter().getGuestId(),
          report.getTarget().getGuestId(), objectKey);
    });
  }

  private void assertSnapshotAndEvidence(ReportWithEvidence fixture, Long reporterId, Long targetId) {
    // 변경 작업을 커밋한 뒤 DB에서 신고와 첨부를 함께 다시 읽는다.
    var saved = jdbc.queryForMap("""
        SELECT r.reporter_guest_id, r.target_guest_id, r.room_id, r.target_nickname, r.public_task_title,
               a.object_key, a.original_filename, a.content_type, a.size_bytes, a.attachment_order
        FROM report r
        JOIN report_attachment a ON a.report_id = r.id
        WHERE r.id = ?
        """, fixture.reportId());
    assertThat(saved)
        .containsEntry("reporter_guest_id", reporterId)
        .containsEntry("target_guest_id", targetId)
        .containsEntry("room_id", ROOM_ID)
        .containsEntry("target_nickname", TARGET_NICKNAME)
        .containsEntry("public_task_title", PUBLIC_TASK_TITLE)
        .containsEntry("object_key", fixture.objectKey())
        .containsEntry("original_filename", EVIDENCE_FILENAME)
        .containsEntry("content_type", "image/png")
        .containsEntry("size_bytes", 1024L)
        .containsEntry("attachment_order", 1);
  }

  private TransactionTemplate transaction() {
    return new TransactionTemplate(transactionManager);
  }

  private static String jdbcUrl() {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  private record ReportWithEvidence(long reportId, long reporterId, long targetId, String objectKey) {
  }
}
