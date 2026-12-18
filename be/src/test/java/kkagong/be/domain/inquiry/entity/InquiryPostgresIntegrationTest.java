package kkagong.be.domain.inquiry.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.service.CaseEvidencePurgePlanner;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.service.GuestDeletionService;
import kkagong.be.domain.inquiry.enums.InquiryStatus;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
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
// 이 JPA 테스트는 삭제 후 참조만 검증하며 자료 파기 판정은 전용 테스트에서 검증한다.
@MockitoBean(types = CaseEvidencePurgePlanner.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class InquiryPostgresIntegrationTest {

  private static final String SCHEMA = "inquiry_test_" + UUID.randomUUID().toString().replace("-", "");
  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final long MAX_ATTACHMENT_BYTES = 5L * 1024 * 1024;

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
    registry.add("spring.datasource.url", InquiryPostgresIntegrationTest::jdbcUrl);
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
  @DisplayName("V22 적용 후 엔티티로 접수하거나 상태를 생략해 삽입한 문의는 RECEIVED로 저장된다")
  void storesNewInquiryWithReceivedStatus() {
    assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '22'", Boolean.class))
        .isTrue();
    long inquiryId = createInquiry();

    transaction().executeWithoutResult(ignored -> {
      var saved = entityManager.find(Inquiry.class, inquiryId);
      assertThat(saved.getStatus()).isEqualTo(InquiryStatus.RECEIVED);
      assertThat(saved.getAssignee()).isNull();
      assertThat(saved.getAssignedAt()).isNull();
      assertThat(saved.getPublicAnswer()).isNull();
      assertThat(saved.getInternalMemo()).isNull();
      assertThat(saved.getAnsweredAt()).isNull();

      // 엔티티의 초기 상태와 별개로 V22의 컬럼 기본값을 확인한다.
      assertThat(jdbc.queryForObject("""
          INSERT INTO inquiry (guest_id, title, body) VALUES (?, '기본 상태 문의', '문의 본문')
          RETURNING status
          """, String.class, saved.getGuest().getGuestId())).isEqualTo(InquiryStatus.RECEIVED.name());
    });
  }

  @Test
  @DisplayName("5 MiB 첨부 세 개의 S3 객체 키가 저장되고 네 번째 첨부는 거부된다")
  void storesThreeAttachmentsAtSizeLimitAndRejectsFourth() {
    long inquiryId = transaction().execute(ignored -> {
      var inquiry = persistInquiry();
      for (int order = 1; order <= 3; order++) {
        persistAttachment(inquiry, order);
      }
      return inquiry.getInquiryId();
    });

    transaction().executeWithoutResult(ignored -> {
      var attachments = entityManager.createQuery("""
          SELECT a FROM InquiryAttachment a WHERE a.inquiry.inquiryId = :inquiryId ORDER BY a.attachmentOrder
          """, InquiryAttachment.class).setParameter("inquiryId", inquiryId).getResultList();
      assertThat(attachments).extracting(InquiryAttachment::getObjectKey)
          .containsExactly(objectKey(inquiryId, 1), objectKey(inquiryId, 2), objectKey(inquiryId, 3));
      assertThat(attachments).allSatisfy(attachment -> {
        assertThat(attachment.getSizeBytes()).isEqualTo(MAX_ATTACHMENT_BYTES);
        assertThat(attachment.getContentType()).isEqualTo("image/png");
      });
    });

    // 새 순번과 이미 사용 중인 순번을 모두 막아 문의당 세 행까지만 허용한다.
    assertThatThrownBy(() -> transaction().executeWithoutResult(ignored -> insertAttachment(inquiryId, 4, 1)))
        .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("inquiry_attachment_order_range");
    assertThatThrownBy(() -> transaction().executeWithoutResult(ignored -> insertAttachment(inquiryId, 3, 1)))
        .isInstanceOf(DuplicateKeyException.class).hasMessageContaining("inquiry_attachment_order_unique");
    assertThat(attachmentCount(inquiryId)).isEqualTo(3L);
  }

  @Test
  @DisplayName("파일당 5 MiB를 1바이트 초과한 첨부는 저장되지 않는다")
  void rejectsAttachmentLargerThanFiveMebibytes() {
    long inquiryId = createInquiry();

    assertThatThrownBy(() -> transaction().executeWithoutResult(ignored ->
        insertAttachment(inquiryId, 1, MAX_ATTACHMENT_BYTES + 1)))
        .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("inquiry_attachment_size");

    assertThat(attachmentCount(inquiryId)).isZero();
  }

  @Test
  @DisplayName("문의 작성자를 삭제하면 작성자 참조만 null로 바뀌고 문의와 첨부는 유지된다")
  void clearsOnlyOwnerReferenceWhenGuestIsDeleted() {
    var inquiry = createAnsweredInquiry();
    var before = snapshotOf(inquiry.id());

    assertThat(guestDeletionService.deleteGuest(inquiry.guestId())).isTrue();

    assertOnlyReferenceCleared(inquiry.id(), before, "guest_id");
  }

  @Test
  @DisplayName("담당 운영자 계정이 삭제되면 담당자 참조만 null로 바뀌고 문의와 첨부는 유지된다")
  void clearsOnlyAssigneeReferenceWhenOperatorIsDeleted() {
    var inquiry = createAnsweredInquiry();
    var before = snapshotOf(inquiry.id());

    // 게스트 삭제로 연결된 매니저 계정도 함께 삭제되는 경로를 사용한다.
    assertThat(guestDeletionService.deleteGuest(inquiry.assigneeGuestId())).isTrue();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM operator_account WHERE id = ?", Long.class,
        inquiry.assigneeId())).isZero();

    assertOnlyReferenceCleared(inquiry.id(), before, "assignee_operator_id");
  }

  private long createInquiry() {
    return transaction().execute(ignored -> persistInquiry().getInquiryId());
  }

  private Inquiry persistInquiry() {
    var inquiry = Inquiry.builder().guest(persistGuest("문의 작성자")).title("첨부 문의").body("문의 본문").build();
    entityManager.persist(inquiry);
    return inquiry;
  }

  private Guest persistGuest(String nickname) {
    var guest = Guest.create(null, nickname, null);
    guest.assignToken(UUID.randomUUID().toString());
    entityManager.persist(guest);
    return guest;
  }

  private void persistAttachment(Inquiry inquiry, int order) {
    entityManager.persist(InquiryAttachment.builder()
        .inquiry(inquiry)
        .objectKey(objectKey(inquiry.getInquiryId(), order))
        .originalFilename("capture-" + order + ".png")
        .contentType("image/png")
        .sizeBytes(MAX_ATTACHMENT_BYTES)
        .attachmentOrder(order)
        .build());
  }

  private void insertAttachment(long inquiryId, int order, long sizeBytes) {
    jdbc.update("""
        INSERT INTO inquiry_attachment (inquiry_id, object_key, original_filename, content_type, size_bytes,
            attachment_order)
        VALUES (?, ?, 'limit.png', 'image/png', ?, ?)
        """, inquiryId, "inquiries/" + inquiryId + "/" + UUID.randomUUID(), sizeBytes, order);
  }

  private long attachmentCount(long inquiryId) {
    return jdbc.queryForObject("SELECT count(*) FROM inquiry_attachment WHERE inquiry_id = ?", Long.class, inquiryId);
  }

  private AnsweredInquiry createAnsweredInquiry() {
    return transaction().execute(ignored -> {
      var inquiry = persistInquiry();
      var operatorGuest = persistGuest("문의 담당자");
      var assignee = OperatorAccount.createManager(operatorGuest.getGuestId());
      entityManager.persist(assignee);
      persistAttachment(inquiry, 1);
      entityManager.flush();

      // 답변 상태 데이터로 삭제 전후의 진행 상태와 답변·메모를 함께 비교한다.
      OffsetDateTime assignedAt = OffsetDateTime.now(ZoneOffset.UTC).withNano(0);
      jdbc.update("""
          UPDATE inquiry SET assignee_operator_id = ?, status = 'ANSWERED', assigned_at = ?, answered_at = ?,
              public_answer = '공개 답변', internal_memo = '내부 메모'
          WHERE id = ?
          """, assignee.getOperatorId(), assignedAt, assignedAt.plusSeconds(1), inquiry.getInquiryId());
      return new AnsweredInquiry(inquiry.getInquiryId(), inquiry.getGuest().getGuestId(),
          operatorGuest.getGuestId(), assignee.getOperatorId());
    });
  }

  private InquirySnapshot snapshotOf(long inquiryId) {
    return new InquirySnapshot(
        jdbc.queryForMap("SELECT * FROM inquiry WHERE id = ?", inquiryId),
        jdbc.queryForList("SELECT * FROM inquiry_attachment WHERE inquiry_id = ? ORDER BY attachment_order", inquiryId));
  }

  private void assertOnlyReferenceCleared(long inquiryId, InquirySnapshot before, String referenceColumn) {
    var expectedInquiry = new LinkedHashMap<>(before.inquiry());
    assertThat(expectedInquiry.put(referenceColumn, null)).isNotNull();
    assertThat(before.attachments()).hasSize(1);
    assertThat(snapshotOf(inquiryId)).isEqualTo(new InquirySnapshot(expectedInquiry, before.attachments()));
  }

  private TransactionTemplate transaction() {
    return new TransactionTemplate(transactionManager);
  }

  private static String objectKey(long inquiryId, int order) {
    return "inquiries/" + inquiryId + "/capture-" + order + ".png";
  }

  private static String jdbcUrl() {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  private record AnsweredInquiry(long id, long guestId, long assigneeGuestId, long assigneeId) {
  }

  private record InquirySnapshot(Map<String, Object> inquiry, List<Map<String, Object>> attachments) {
  }
}
