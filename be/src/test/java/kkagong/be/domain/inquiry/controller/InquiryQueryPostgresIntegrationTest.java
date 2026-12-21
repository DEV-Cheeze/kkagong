package kkagong.be.domain.inquiry.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.UUID;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.service.AuthService;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.domain.inquiry.enums.InquiryStatus;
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
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(properties = {
    "spring.jpa.show-sql=false",
    "kkagong.guest.expiration-cleanup-cron=-",
    "kkagong.guest.access-ip-cleanup-cron=-",
    "kkagong.network.trusted-proxies="
})
@AutoConfigureMockMvc
@ActiveProfiles("postgresql")
class InquiryQueryPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final String SCHEMA = "inquiry_query_" + UUID.randomUUID().toString().replace("-", "");
  private static final String PATH = "/api/v1/inquiries";
  private static final String DOWNLOAD_PATH = PATH + "/{inquiryId}/attachments/{attachmentId}";
  private static final String BLOCKED_IP = "192.0.2.19";
  private static final String ATTACHMENT_BUCKET = "inquiry-download-test";
  private static final String DOWNLOAD_FILENAME = "문의 화면 캡처.png";
  private static final byte[] DOWNLOAD_BYTES = Base64.getDecoder().decode(
      "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jZfkAAAAASUVORK5CYII=");
  private static final String BODY = "타이머를 사용하다가\n남은 시간이 사라졌어요.";
  private static final String DRAFT_ANSWER = "검토 중인 답변 초안";
  private static final String FINAL_ANSWER = "잔여시간 복구 문제를 수정했습니다.";
  private static final String INTERNAL_MEMO = "운영자만 확인할 메모";
  private static final OffsetDateTime CREATED_AT = OffsetDateTime.parse("2026-12-15T08:30:00+09:00");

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

  @MockitoBean(name = "inquiryS3Client", enforceOverride = true)
  private S3Client s3;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", InquiryQueryPostgresIntegrationTest::jdbcUrl);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
    registry.add("kkagong.inquiry.s3.bucket", () -> ATTACHMENT_BUCKET);
  }

  @BeforeEach
  void clearIpBlocks() {
    transaction().executeWithoutResult(ignored -> jdbc.update("DELETE FROM ip_block"));
  }

  @AfterAll
  static void dropTestSchema() {
    var cleanup = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  @DisplayName("차단 IP의 게스트는 본인 문의 목록과 확정 답변을 조회할 수 있다")
  void readsOwnInquiriesAndFinalAnswerFromBlockedIp() throws Exception {
    var owner = registerGuest("문의 작성자");
    var other = registerGuest("다른 게스트");
    long ownInquiry = insertInquiry(owner.id(), "타이머 문의", InquiryStatus.ANSWERED, CREATED_AT);
    long otherInquiry = insertInquiry(other.id(), "다른 문의", InquiryStatus.RECEIVED, CREATED_AT);
    blockIp();

    // 동일한 IP에서 일반 조회를 막는 활성 차단 규칙이 있는지 먼저 확인한다.
    mvc.perform(get("/api/v1/timer").cookie(owner.cookie()).with(fromAddress(BLOCKED_IP)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.data.reasonCode").value("IP_BLOCKED"));

    mvc.perform(get(PATH).cookie(owner.cookie()).with(fromAddress(BLOCKED_IP)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.inquiries.length()").value(1))
        .andExpect(jsonPath("$.data.inquiries[0].inquiryId").value(ownInquiry))
        .andExpect(jsonPath("$.data.inquiries[0].title").value("타이머 문의"))
        .andExpect(jsonPath("$.data.inquiries[0].status").value("ANSWERED"))
        .andExpect(jsonPath("$.data.inquiries[0].createdAt").value(CREATED_AT.toInstant().toString()))
        .andExpect(jsonPath("$.data.totalElements").value(1));

    mvc.perform(get(PATH + "/{inquiryId}", ownInquiry).cookie(owner.cookie()).with(fromAddress(BLOCKED_IP)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.inquiryId").value(ownInquiry))
        .andExpect(jsonPath("$.data.body").value(BODY))
        .andExpect(jsonPath("$.data.status").value("ANSWERED"))
        .andExpect(jsonPath("$.data.publicAnswer").value(FINAL_ANSWER))
        .andExpect(jsonPath("$.data.answeredAt").value(CREATED_AT.plusMinutes(30).toInstant().toString()))
        .andExpect(jsonPath("$.data.internalMemo").doesNotHaveJsonPath());

    mvc.perform(get(PATH + "/{inquiryId}", otherInquiry).cookie(owner.cookie()).with(fromAddress(BLOCKED_IP)))
        .andExpect(status().isNotFound());
    mvc.perform(head(PATH).cookie(owner.cookie()).with(fromAddress(BLOCKED_IP)))
        .andExpect(status().isOk());
    mvc.perform(head(PATH + "/{inquiryId}", ownInquiry).cookie(owner.cookie()).with(fromAddress(BLOCKED_IP)))
        .andExpect(status().isOk());
  }

  @ParameterizedTest(name = "차단 IP 여부 {0}")
  @ValueSource(booleans = {false, true})
  @DisplayName("쿠키 없이 문의 목록과 상세를 조회하면 401을 반환한다")
  void requiresCookieForListAndDetail(boolean blocked) throws Exception {
    var owner = registerGuest("문의 작성자");
    long inquiryId = insertInquiry(owner.id(), "타이머 문의", InquiryStatus.RECEIVED, CREATED_AT);
    if (blocked) {
      blockIp();
    }
    var address = fromAddress(blocked ? BLOCKED_IP : "192.0.2.20");

    mvc.perform(get(PATH).with(address)).andExpect(status().isUnauthorized());
    mvc.perform(get(PATH + "/{inquiryId}", inquiryId).with(address)).andExpect(status().isUnauthorized());
    mvc.perform(head(PATH).with(address)).andExpect(status().isUnauthorized());
    mvc.perform(head(PATH + "/{inquiryId}", inquiryId).with(address)).andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("타인의 문의와 존재하지 않는 문의는 동일한 404 응답을 반환한다")
  void returnsSameNotFoundForUnownedAndMissingInquiry() throws Exception {
    var owner = registerGuest("문의 작성자");
    var other = registerGuest("다른 게스트");
    long inquiryId = insertInquiry(owner.id(), "타이머 문의", InquiryStatus.RECEIVED, CREATED_AT);

    var unowned = mvc.perform(get(PATH + "/{inquiryId}", inquiryId).cookie(other.cookie()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value(404))
        .andReturn().getResponse();
    var missing = mvc.perform(get(PATH + "/{inquiryId}", Long.MAX_VALUE).cookie(other.cookie()))
        .andExpect(status().isNotFound())
        .andReturn().getResponse();

    assertThat(unowned.getContentAsString(StandardCharsets.UTF_8))
        .isEqualTo(missing.getContentAsString(StandardCharsets.UTF_8));
  }

  @Test
  @DisplayName("목록 페이지와 전체 건수에는 본인 문의만 ID 내림차순으로 반영된다")
  void paginatesOwnInquiriesByDescendingId() throws Exception {
    var owner = registerGuest("문의 작성자");
    var other = registerGuest("다른 게스트");

    // ID와 접수 시각의 순서를 다르게 넣어 ID로 정렬하는지 확인한다.
    long first = insertInquiry(owner.id(), "첫 문의", InquiryStatus.RECEIVED, CREATED_AT.plusMinutes(20));
    insertInquiry(other.id(), "다른 문의", InquiryStatus.RECEIVED, CREATED_AT);
    long second = insertInquiry(owner.id(), "둘째 문의", InquiryStatus.IN_PROGRESS, CREATED_AT.plusMinutes(10));
    long third = insertInquiry(owner.id(), "셋째 문의", InquiryStatus.ANSWERED, CREATED_AT);

    assertListPage(owner.cookie(), 0, 2, 3, 2, third, second);
    assertListPage(owner.cookie(), 1, 2, 3, 2, first);
    assertListPage(owner.cookie(), 2, 2, 3, 2);
  }

  @Test
  @DisplayName("목록 쿼리를 생략한 상태에서 본인 문의가 없으면 기본 페이지와 빈 배열을 반환한다")
  void returnsEmptyListWithDefaultPage() throws Exception {
    var owner = registerGuest("문의 작성자");

    mvc.perform(get(PATH).cookie(owner.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.page").value(0))
        .andExpect(jsonPath("$.data.size").value(20))
        .andExpect(jsonPath("$.data.totalElements").value(0))
        .andExpect(jsonPath("$.data.totalPages").value(0))
        .andExpect(jsonPath("$.data.inquiries").isArray())
        .andExpect(jsonPath("$.data.inquiries").isEmpty());
  }

  @ParameterizedTest(name = "page={0}, size={1}")
  @CsvSource({"-1,20", "0,0", "0,101"})
  @DisplayName("허용 범위를 벗어난 페이지 입력은 400을 반환한다")
  void rejectsInvalidPage(int page, int size) throws Exception {
    var owner = registerGuest("문의 작성자");

    mvc.perform(get(PATH).cookie(owner.cookie()).param("page", String.valueOf(page))
            .param("size", String.valueOf(size)))
        .andExpect(status().isBadRequest());
  }

  @Test
  @DisplayName("상세는 해당 문의의 첨부 정보만 등록 순서대로 반환한다")
  void returnsOwnInquiryAttachmentsInAttachmentOrder() throws Exception {
    var owner = registerGuest("문의 작성자");
    long inquiryId = insertInquiry(owner.id(), "첨부가 있는 문의", InquiryStatus.RECEIVED, CREATED_AT);
    long anotherInquiry = insertInquiry(owner.id(), "별도 문의", InquiryStatus.RECEIVED, CREATED_AT);
    insertAttachment(anotherInquiry, 1, "unrelated.png", "image/png", 512);

    // 행이 생성된 순서와 파일의 첨부 순서가 같지 않은 데이터를 사용한다.
    var third = insertAttachment(inquiryId, 3, "third.png", "image/png", 300);
    var first = insertAttachment(inquiryId, 1, "first.png", "image/png", 100);
    var second = insertAttachment(inquiryId, 2, "second.jpeg", "image/jpeg", 200);

    mvc.perform(get(PATH + "/{inquiryId}", inquiryId).cookie(owner.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.attachments.length()").value(3))
        .andExpect(jsonPath("$.data.attachments[0].attachmentId").value(first.id()))
        .andExpect(jsonPath("$.data.attachments[0].originalFilename").value("first.png"))
        .andExpect(jsonPath("$.data.attachments[1].attachmentId").value(second.id()))
        .andExpect(jsonPath("$.data.attachments[1].originalFilename").value("second.jpeg"))
        .andExpect(jsonPath("$.data.attachments[1].contentType").value("image/jpeg"))
        .andExpect(jsonPath("$.data.attachments[1].sizeBytes").value(200))
        .andExpect(jsonPath("$.data.attachments[1].objectKey").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.data.attachments[2].attachmentId").value(third.id()));
  }

  @ParameterizedTest
  @EnumSource(value = InquiryStatus.class, names = {"RECEIVED", "IN_PROGRESS"})
  @DisplayName("미완료 문의는 답변 초안을 저장해도 공개 답변과 완료 시각이 null이다")
  void hidesReplyUntilAnswered(InquiryStatus inquiryStatus) throws Exception {
    var owner = registerGuest("문의 작성자");
    long inquiryId = insertInquiry(owner.id(), "답변 대기 문의", inquiryStatus, CREATED_AT);

    mvc.perform(get(PATH + "/{inquiryId}", inquiryId).cookie(owner.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value(inquiryStatus.name()))
        .andExpect(jsonPath("$.data.publicAnswer").value(nullValue()))
        .andExpect(jsonPath("$.data.answeredAt").value(nullValue()))
        .andExpect(jsonPath("$.data.internalMemo").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.data.attachments").isArray())
        .andExpect(jsonPath("$.data.attachments").isEmpty());
  }

  @Test
  @DisplayName("본인 첨부의 파일 바이트와 다운로드 헤더를 반환하고 전송 후 S3 스트림을 닫는다")
  void downloadsOwnAttachmentWithBytesAndHeaders() throws Exception {
    var owner = registerGuest("문의 작성자");
    long inquiryId = insertInquiry(owner.id(), "첨부가 있는 문의", InquiryStatus.RECEIVED, CREATED_AT);
    var attachment = insertDownloadableAttachment(inquiryId);

    var headResponse = mvc.perform(head(DOWNLOAD_PATH, inquiryId, attachment.id()).cookie(owner.cookie()))
        .andExpect(status().isOk())
        .andExpect(content().bytes(new byte[0]))
        .andReturn().getResponse();
    assertDownloadHeaders(headResponse);
    verifyNoInteractions(s3);

    var request = downloadRequest(attachment);
    var stream = stubDownload(request);
    var response = mvc.perform(get(DOWNLOAD_PATH, inquiryId, attachment.id()).cookie(owner.cookie()))
        .andExpect(status().isOk())
        .andExpect(content().bytes(DOWNLOAD_BYTES))
        .andReturn().getResponse();

    assertDownloadHeaders(response);
    verify(s3).getObject(request);
    verifyNoMoreInteractions(s3);
    verify(stream).close();
  }

  @Test
  @DisplayName("쿠키 없이 첨부를 요청하면 401을 반환하고 S3에 접근하지 않는다")
  void requiresCookieForAttachmentDownload() throws Exception {
    var owner = registerGuest("문의 작성자");
    long inquiryId = insertInquiry(owner.id(), "첨부가 있는 문의", InquiryStatus.RECEIVED, CREATED_AT);
    var attachment = insertDownloadableAttachment(inquiryId);

    mvc.perform(get(DOWNLOAD_PATH, inquiryId, attachment.id())).andExpect(status().isUnauthorized());
    mvc.perform(head(DOWNLOAD_PATH, inquiryId, attachment.id())).andExpect(status().isUnauthorized());
    verifyNoInteractions(s3);
  }

  @Test
  @DisplayName("타인 문의와 다른 문의에 속한 첨부를 요청하면 S3 호출 없이 404를 반환한다")
  void deniesDownloadsOutsideOwnInquiry() throws Exception {
    var owner = registerGuest("문의 작성자");
    var other = registerGuest("다른 게스트");
    long inquiryId = insertInquiry(owner.id(), "첨부가 있는 문의", InquiryStatus.RECEIVED, CREATED_AT);
    long anotherInquiry = insertInquiry(owner.id(), "같은 작성자의 별도 문의", InquiryStatus.RECEIVED, CREATED_AT);
    var attachment = insertDownloadableAttachment(inquiryId);

    mvc.perform(get(DOWNLOAD_PATH, inquiryId, attachment.id()).cookie(other.cookie()))
        .andExpect(status().isNotFound());
    mvc.perform(get(DOWNLOAD_PATH, anotherInquiry, attachment.id()).cookie(owner.cookie()))
        .andExpect(status().isNotFound());
    mvc.perform(get(DOWNLOAD_PATH, inquiryId, Long.MAX_VALUE).cookie(owner.cookie()))
        .andExpect(status().isNotFound());
    verifyNoInteractions(s3);
  }

  @Test
  @DisplayName("IP 차단 중에는 S3 호출 없이 403이고 해제 후에는 본인 첨부만 다운로드할 수 있다")
  void allowsOnlyOwnAttachmentAfterIpBlockRelease() throws Exception {
    var owner = registerGuest("문의 작성자");
    var other = registerGuest("다른 게스트");
    long ownInquiry = insertInquiry(owner.id(), "내 첨부 문의", InquiryStatus.RECEIVED, CREATED_AT);
    long otherInquiry = insertInquiry(other.id(), "타인 첨부 문의", InquiryStatus.RECEIVED, CREATED_AT);
    var ownAttachment = insertDownloadableAttachment(ownInquiry);
    var otherAttachment = insertDownloadableAttachment(otherInquiry);
    long blockId = blockIp();
    var address = fromAddress(BLOCKED_IP);

    mvc.perform(get(DOWNLOAD_PATH, ownInquiry, ownAttachment.id()).cookie(owner.cookie()).with(address))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.data.reasonCode").value("IP_BLOCKED"));
    mvc.perform(head(DOWNLOAD_PATH, ownInquiry, ownAttachment.id()).cookie(owner.cookie()).with(address))
        .andExpect(status().isForbidden());
    verifyNoInteractions(s3);

    // 차단 해제를 커밋한 뒤 같은 IP와 쿠키로 다시 요청한다.
    transaction().executeWithoutResult(ignored -> assertThat(jdbc.update(
        "UPDATE ip_block SET released_at = CURRENT_TIMESTAMP WHERE id = ?", blockId)).isEqualTo(1));
    var request = downloadRequest(ownAttachment);
    stubDownload(request);

    mvc.perform(get(DOWNLOAD_PATH, ownInquiry, ownAttachment.id()).cookie(owner.cookie()).with(address))
        .andExpect(status().isOk())
        .andExpect(content().bytes(DOWNLOAD_BYTES));
    mvc.perform(get(DOWNLOAD_PATH, otherInquiry, otherAttachment.id()).cookie(owner.cookie()).with(address))
        .andExpect(status().isNotFound());

    verify(s3).getObject(request);
    verifyNoMoreInteractions(s3);
  }

  private void assertDownloadHeaders(MockHttpServletResponse response) {
    assertThat(response.getContentType()).isEqualTo(MediaType.IMAGE_PNG_VALUE);
    assertThat(response.getHeader(HttpHeaders.CONTENT_LENGTH)).isEqualTo(String.valueOf(DOWNLOAD_BYTES.length));
    assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");

    var disposition = ContentDisposition.parse(response.getHeader(HttpHeaders.CONTENT_DISPOSITION));
    assertThat(disposition.isAttachment()).isTrue();
    assertThat(disposition.getFilename()).isEqualTo(DOWNLOAD_FILENAME);
  }

  private AttachmentFixture insertDownloadableAttachment(long inquiryId) {
    return insertAttachment(inquiryId, 1, DOWNLOAD_FILENAME, MediaType.IMAGE_PNG_VALUE, DOWNLOAD_BYTES.length);
  }

  private GetObjectRequest downloadRequest(AttachmentFixture attachment) {
    return GetObjectRequest.builder().bucket(ATTACHMENT_BUCKET).key(attachment.objectKey()).build();
  }

  private ByteArrayInputStream stubDownload(GetObjectRequest request) {
    var stream = spy(new ByteArrayInputStream(DOWNLOAD_BYTES));
    var object = GetObjectResponse.builder()
        .contentType(MediaType.IMAGE_PNG_VALUE)
        .contentLength((long) DOWNLOAD_BYTES.length)
        .build();
    when(s3.getObject(request)).thenReturn(new ResponseInputStream<>(object, stream));
    return stream;
  }

  private void assertListPage(Cookie cookie, int page, int size, int totalElements, int totalPages, long... ids)
      throws Exception {
    var result = mvc.perform(get(PATH).cookie(cookie).param("page", String.valueOf(page))
            .param("size", String.valueOf(size)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.page").value(page))
        .andExpect(jsonPath("$.data.size").value(size))
        .andExpect(jsonPath("$.data.totalElements").value(totalElements))
        .andExpect(jsonPath("$.data.totalPages").value(totalPages))
        .andExpect(jsonPath("$.data.inquiries.length()").value(ids.length));

    for (int index = 0; index < ids.length; index++) {
      result.andExpect(jsonPath("$.data.inquiries[%d].inquiryId", index).value(ids[index]));
    }
  }

  private GuestSession registerGuest(String nickname) {
    String token = guestService.guestSignUp(new GuestSignUpRequest(nickname, null, null));
    return new GuestSession(authService.validateHttpSession(token), new Cookie("guestId", token));
  }

  private long insertInquiry(long guestId, String title, InquiryStatus status, OffsetDateTime createdAt) {
    boolean answered = status == InquiryStatus.ANSWERED;
    OffsetDateTime assignedAt = status == InquiryStatus.RECEIVED ? null : createdAt.plusMinutes(10);
    OffsetDateTime answeredAt = answered ? createdAt.plusMinutes(30) : null;
    return transaction().execute(ignored -> jdbc.queryForObject("""
        INSERT INTO inquiry (guest_id, title, body, status, created_at, assigned_at, answered_at,
            public_answer, internal_memo)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
        RETURNING id
        """, Long.class, guestId, title, BODY, status.name(), createdAt, assignedAt, answeredAt,
        answered ? FINAL_ANSWER : DRAFT_ANSWER, INTERNAL_MEMO));
  }

  private AttachmentFixture insertAttachment(long inquiryId, int order, String filename, String contentType,
      long sizeBytes) {
    String objectKey = "inquiries/" + UUID.randomUUID();
    long id = transaction().execute(ignored -> jdbc.queryForObject("""
        INSERT INTO inquiry_attachment (inquiry_id, object_key, original_filename, content_type, size_bytes,
            attachment_order)
        VALUES (?, ?, ?, ?, ?, ?)
        RETURNING id
        """, Long.class, inquiryId, objectKey, filename, contentType, sizeBytes, order));
    return new AttachmentFixture(id, objectKey);
  }

  private long blockIp() {
    return transaction().execute(ignored -> jdbc.queryForObject("""
        INSERT INTO ip_block (ip_address, started_at, expires_at)
        VALUES (CAST(? AS inet), CURRENT_TIMESTAMP, CURRENT_TIMESTAMP + INTERVAL '1 hour')
        RETURNING id
        """, Long.class, BLOCKED_IP));
  }

  private TransactionTemplate transaction() {
    return new TransactionTemplate(transactionManager);
  }

  private static RequestPostProcessor fromAddress(String address) {
    return request -> {
      request.setRemoteAddr(address);
      return request;
    };
  }

  private static String jdbcUrl() {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  private record GuestSession(long id, Cookie cookie) {
  }

  private record AttachmentFixture(long id, String objectKey) {
  }
}
