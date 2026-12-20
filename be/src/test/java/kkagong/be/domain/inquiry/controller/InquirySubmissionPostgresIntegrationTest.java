package kkagong.be.domain.inquiry.controller;

import static kkagong.be.domain.notification.enums.GuestNotificationType.INQUIRY_RECEIVED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.service.AuthService;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.domain.notification.GuestNotificationTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "server.address=127.0.0.1",
    "spring.jpa.show-sql=false",
    "kkagong.guest.expiration-cleanup-cron=-",
    "kkagong.guest.access-ip-cleanup-cron=-"
})
@ActiveProfiles("postgresql")
@Import(GuestNotificationTestSupport.class)
@ExtendWith(OutputCaptureExtension.class)
class InquirySubmissionPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final String SCHEMA = "inquiry_api_" + UUID.randomUUID().toString().replace("-", "");
  private static final String PATH = "/api/v1/inquiries";
  private static final String BLOCKED_IP = "192.0.2.19";
  private static final String BUCKET = "inquiry-attachments-test";
  private static final int MAX_FILE_BYTES = 5 * 1024 * 1024;

  @LocalServerPort
  private int port;

  @Autowired
  private JdbcTemplate jdbc;
  @Autowired
  private GuestService guestService;
  @Autowired
  private AuthService authService;
  @Autowired
  private ObjectMapper objectMapper;
  @Autowired
  private PlatformTransactionManager transactionManager;
  @Autowired
  private GuestNotificationTestSupport notifications;

  @MockitoBean(name = "inquiryS3Client", enforceOverride = true)
  private S3Client s3;

  private final Map<String, UploadedObject> uploadedObjects = new ConcurrentHashMap<>();
  private RestClient http;
  private String token;
  private Long guestId;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", InquirySubmissionPostgresIntegrationTest::jdbcUrl);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
    registry.add("kkagong.network.trusted-proxies", () -> "127.0.0.1");
    registry.add("kkagong.inquiry.s3.bucket", () -> BUCKET);
  }

  @BeforeEach
  void setUp() {
    transaction().executeWithoutResult(ignored -> {
      jdbc.update("DELETE FROM inquiry");
      jdbc.update("DELETE FROM ip_block");
    });
    token = guestService.guestSignUp(new GuestSignUpRequest("문의 작성자", null, null));
    guestId = authService.validateHttpSession(token);
    http = RestClient.builder().baseUrl("http://127.0.0.1:" + port).build();

    // AWS 요청과 본문을 기록하고, 업로드한 버전을 지정한 삭제가 파일을 지우도록 한다.
    uploadedObjects.clear();
    doAnswer(call -> storeObject(call.getArgument(0), call.getArgument(1)))
        .when(s3).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    doAnswer(call -> {
      DeleteObjectRequest request = call.getArgument(0);
      uploadedObjects.computeIfPresent(request.key(), (key, object) ->
          object.request().bucket().equals(request.bucket()) && object.versionId().equals(request.versionId())
              ? null : object);
      return DeleteObjectResponse.builder().build();
    }).when(s3).deleteObject(any(DeleteObjectRequest.class));
  }

  @AfterAll
  static void dropTestSchema() {
    var cleanup = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  @DisplayName("차단 IP의 게스트는 쿠키로 인증하면 PNG·JPEG를 첨부해 문의를 접수할 수 있다")
  void acceptsAuthenticatedInquiryFromBlockedIp() throws IOException {
    blockIp();
    var blocked = http.get().uri("/api/v1/timer")
        .header("X-Forwarded-For", BLOCKED_IP)
        .header(HttpHeaders.COOKIE, "guestId=" + token)
        .exchange((request, response) -> readResponse(response));
    assertResponseStatus(blocked, 403);
    assertThat(blocked.getBody().path("data").path("reasonCode").asString()).isEqualTo("IP_BLOCKED");

    var png = new Attachment("capture.png", image("png"));
    var jpeg = new Attachment("picture.JPEG", image("jpeg"));
    long id = assertCreated(submit(token, "  문의  ", "  첫 줄\n둘째 줄  ", png, jpeg));
    assertSavedInquiry(id, "문의", "첫 줄\n둘째 줄");
    notifications.assertOnlyRecipient(INQUIRY_RECEIVED, id, guestId);

    var saved = savedAttachments(id);
    assertThat(saved).hasSize(2);
    assertThat(uploadedObjects).hasSize(2);
    assertSavedAttachment(saved.get(0), png, "image/png", 1);
    assertSavedAttachment(saved.get(1), jpeg, "image/jpeg", 2);
  }

  @Test
  @DisplayName("차단 IP에서 쿠키 없이 문의를 접수하면 401이고 첨부도 업로드하지 않는다")
  void rejectsAbsentCookieOnBlockedIp() throws IOException {
    blockIp();
    assertRejectedBeforeUpload(submit(null, "제목", "본문", new Attachment("capture.png", image("png"))), 401);
  }

  @Test
  @DisplayName("첨부 없이 앞뒤 공백 제거 후 최소·최대 길이의 문의를 저장한다")
  void storesTextAtBothLengthLimitsWithoutAttachments() {
    assertSavedInquiry(assertCreated(submit(token, " 가 ", " 나 ")), "가", "나");
    String title = "📚".repeat(80);
    String body = "가\n" + "나".repeat(2998);
    assertSavedInquiry(assertCreated(submit(token, " " + title + " ", "\n" + body + "\n")), title, body);

    assertThat(jdbc.queryForObject("SELECT count(*) FROM inquiry_attachment", Long.class)).isZero();
    verifyNoInteractions(s3);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidText")
  @DisplayName("제목·본문이 누락·공백이거나 허용 길이를 넘으면 400을 반환한다")
  void rejectsInvalidText(String scenario, String title, String body) throws IOException {
    assertRejectedBeforeUpload(submit(token, title, body, new Attachment("capture.png", image("png"))), 400);
  }

  static Stream<Arguments> invalidText() {
    return Stream.of(
        Arguments.of("제목 누락", null, "본문"),
        Arguments.of("본문 누락", "제목", null),
        Arguments.of("공백 제목", " \t ", "본문"),
        Arguments.of("공백 본문", "제목", " \n "),
        Arguments.of("제목 81자", "가".repeat(81), "본문"),
        Arguments.of("본문 3,001자", "제목", "나".repeat(3001)));
  }

  @ParameterizedTest
  @MethodSource("invalidAttachments")
  @DisplayName("확장자·실제 형식·파일 내용이 잘못되면 앞선 정상 첨부도 업로드하지 않는다")
  void rejectsInvalidAttachmentBeforeUploadingAnyFiles(Attachment invalid) throws IOException {
    assertRejectedBeforeUpload(submit(token, "제목", "본문", new Attachment("valid.png", image("png")), invalid), 400);
  }

  static Stream<Attachment> invalidAttachments() throws IOException {
    byte[] png = image("png");
    return Stream.of(
        new Attachment("unsupported.gif", png),
        new Attachment("mismatched.jpg", png),
        new Attachment("text.png", "이미지가 아닌 파일".getBytes(StandardCharsets.UTF_8)),
        new Attachment("truncated.png", Arrays.copyOf(png, 8)),
        new Attachment("empty.png", new byte[0]));
  }

  @Test
  @DisplayName("문의당 첨부 네 개는 파일 크기가 작아도 400으로 거부한다")
  void rejectsFourthAttachment() throws IOException {
    var png = new Attachment("capture.png", image("png"));
    assertRejectedBeforeUpload(submit(token, "제목", "본문", png, png, png, png), 400);
  }

  @Test
  @DisplayName("HTTP multipart로 파일당 5 MiB·합계 15 MiB인 첨부 세 개를 접수한다")
  void acceptsThreeAttachmentsAtSizeLimit() throws IOException {
    byte[] png = pngWithSize(MAX_FILE_BYTES);
    var first = new Attachment("first.png", png);
    var second = new Attachment("second.png", png);
    var third = new Attachment("third.png", png);

    long id = assertCreated(submit(token, "크기 경계", "본문", first, second, third));
    var saved = savedAttachments(id);
    assertThat(saved).hasSize(3);
    assertThat(saved.stream().mapToLong(SavedAttachment::sizeBytes).sum()).isEqualTo(15L * 1024 * 1024);
    assertSavedAttachment(saved.get(0), first, "image/png", 1);
    assertSavedAttachment(saved.get(1), second, "image/png", 2);
    assertSavedAttachment(saved.get(2), third, "image/png", 3);
  }

  @ParameterizedTest(name = "파일 {0}개")
  @ValueSource(ints = {1, 3})
  @DisplayName("파일당 5 MiB 또는 합계 15 MiB를 1바이트 초과하면 413으로 거부한다")
  void rejectsOversizedMultipart(int fileCount) throws IOException {
    var oversized = new Attachment("oversized.png", pngWithSize(MAX_FILE_BYTES + 1));
    Attachment[] files = {oversized};
    if (fileCount == 3) {
      var atLimit = new Attachment("limit.png", pngWithSize(MAX_FILE_BYTES));
      files = new Attachment[] {atLimit, atLimit, oversized};
    }

    assertRejectedBeforeUpload(submit(token, "크기 초과", "본문", files), 413);
  }

  @Test
  @DisplayName("두 번째 S3 업로드가 실패하면 앞서 업로드한 파일을 지우고 문의·첨부 행을 남기지 않는다")
  void deletesUploadedObjectWhenLaterUploadFails() throws IOException {
    var attempts = new AtomicInteger();
    doAnswer(call -> {
      if (attempts.incrementAndGet() == 2) {
        throw SdkClientException.create("테스트용 S3 업로드 실패");
      }
      return storeObject(call.getArgument(0), call.getArgument(1));
    }).when(s3).putObject(any(PutObjectRequest.class), any(RequestBody.class));

    var png = new Attachment("capture.png", image("png"));
    assertResponseStatus(submit(token, "업로드 실패", "본문", png, png), 500);

    verify(s3, times(2)).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    verify(s3, times(2)).deleteObject(any(DeleteObjectRequest.class));
    assertThat(uploadedObjects).isEmpty();
    assertNoInquiryRows();
  }

  @Test
  @DisplayName("PostgreSQL 커밋에서 첨부 저장이 실패하면 문의·첨부가 롤백되고 모든 S3 객체가 정리된다")
  void rollsBackAndDeletesObjectsWhenDatabaseCommitFails() throws IOException {
    // 순번 2의 첨부까지 INSERT한 뒤 커밋에서 실패하도록 지연 검사 제약을 추가한다.
    transaction().executeWithoutResult(ignored -> {
      jdbc.execute("CREATE TABLE inquiry_test_allowed_order (attachment_order INTEGER PRIMARY KEY)");
      jdbc.update("INSERT INTO inquiry_test_allowed_order VALUES (1)");
      jdbc.execute("""
          ALTER TABLE inquiry_attachment ADD CONSTRAINT inquiry_test_attachment_commit
            FOREIGN KEY (attachment_order) REFERENCES inquiry_test_allowed_order (attachment_order)
            DEFERRABLE INITIALLY DEFERRED
          """);
    });

    try {
      var png = new Attachment("capture.png", image("png"));
      assertResponseStatus(submit(token, "커밋 실패", "본문", png, png), 500);

      verify(s3, times(2)).putObject(any(PutObjectRequest.class), any(RequestBody.class));
      verify(s3, times(2)).deleteObject(any(DeleteObjectRequest.class));
      assertThat(uploadedObjects).isEmpty();
      assertNoInquiryRows();
      notifications.assertNoNotification(INQUIRY_RECEIVED, guestId);
    } finally {
      transaction().executeWithoutResult(ignored -> {
        jdbc.execute("ALTER TABLE inquiry_attachment DROP CONSTRAINT inquiry_test_attachment_commit");
        jdbc.execute("DROP TABLE inquiry_test_allowed_order");
      });
    }
  }

  @Test
  @DisplayName("접수 알림의 PostgreSQL 저장이 실패해도 문의 접수는 201로 성공한다")
  void acceptsInquiryWhenNotificationInsertFails(CapturedOutput output) {
    notifications.rejectNotificationInsert(INQUIRY_RECEIVED, guestId);
    try {
      long inquiryId = assertCreated(submit(token, "접수 알림 실패", "문의 본문"));

      assertSavedInquiry(inquiryId, "접수 알림 실패", "문의 본문");
      notifications.assertNoNotification(INQUIRY_RECEIVED, guestId);
      assertThat(output).contains("게스트 알림 저장 실패. guestId=" + guestId + ", type=INQUIRY_RECEIVED, sourceId=" + inquiryId)
          .contains("reject_test_notification_insert");
    } finally {
      notifications.restoreNotificationInsert();
    }
  }

  private void blockIp() {
    transaction().executeWithoutResult(ignored -> jdbc.update("""
        INSERT INTO ip_block (ip_address, started_at, expires_at)
        VALUES (CAST(? AS inet), CURRENT_TIMESTAMP, CURRENT_TIMESTAMP + INTERVAL '1 hour')
        """, BLOCKED_IP));
  }

  private TransactionTemplate transaction() {
    return new TransactionTemplate(transactionManager);
  }

  private ResponseEntity<JsonNode> submit(String guestToken, String title, String body, Attachment... attachments) {
    var form = new LinkedMultiValueMap<String, Object>();
    if (title != null) {
      form.add("title", title);
    }
    if (body != null) {
      form.add("body", body);
    }
    for (Attachment attachment : attachments) {
      var resource = new ByteArrayResource(attachment.bytes()) {
        @Override
        public String getFilename() {
          return attachment.filename();
        }
      };
      var headers = new HttpHeaders();
      headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
      form.add("attachments", new HttpEntity<>(resource, headers));
    }

    var request = http.post().uri(PATH)
        .header("X-Forwarded-For", BLOCKED_IP)
        .contentType(MediaType.MULTIPART_FORM_DATA);
    if (guestToken != null) {
      request.header(HttpHeaders.COOKIE, "guestId=" + guestToken);
    }
    return request.body(form).exchange((outgoing, response) -> readResponse(response));
  }

  private ResponseEntity<JsonNode> readResponse(ClientHttpResponse response) throws IOException {
    return ResponseEntity.status(response.getStatusCode()).body(objectMapper.readTree(response.getBody()));
  }

  private static void assertResponseStatus(ResponseEntity<JsonNode> response, int status) {
    assertThat(response.getStatusCode().value()).as("HTTP 응답 %s", response.getBody()).isEqualTo(status);
    assertThat(response.getBody().path("code").asInt()).isEqualTo(status);
  }

  private static long assertCreated(ResponseEntity<JsonNode> response) {
    assertResponseStatus(response, 201);
    var data = response.getBody().path("data");
    assertThat(data.path("status").asString()).isEqualTo("RECEIVED");
    long id = data.path("inquiryId").asLong();
    assertThat(id).isPositive();
    return id;
  }

  private void assertSavedInquiry(long id, String title, String body) {
    assertThat(jdbc.queryForMap("SELECT guest_id, status, title, body FROM inquiry WHERE id = ?", id))
        .containsEntry("guest_id", guestId)
        .containsEntry("status", "RECEIVED")
        .containsEntry("title", title)
        .containsEntry("body", body);
  }

  private List<SavedAttachment> savedAttachments(long inquiryId) {
    return jdbc.query("""
        SELECT object_key, original_filename, content_type, size_bytes, attachment_order
        FROM inquiry_attachment WHERE inquiry_id = ? ORDER BY attachment_order
        """, (row, index) -> new SavedAttachment(row.getString("object_key"),
        row.getString("original_filename"), row.getString("content_type"), row.getLong("size_bytes"),
        row.getInt("attachment_order")), inquiryId);
  }

  private void assertSavedAttachment(SavedAttachment saved, Attachment submitted, String contentType, int order) {
    assertThat(saved.objectKey()).startsWith("inquiries/").doesNotContain(submitted.filename());
    assertThat(saved).isEqualTo(new SavedAttachment(saved.objectKey(), submitted.filename(), contentType,
        submitted.bytes().length, order));
    assertThat(uploadedObjects).containsKey(saved.objectKey());
    var uploaded = uploadedObjects.get(saved.objectKey());
    assertThat(uploaded.request().contentType()).isEqualTo(contentType);
    assertThat(uploaded.request().bucket()).isEqualTo(BUCKET);
    assertThat(uploaded.bytes()).isEqualTo(submitted.bytes());
  }

  private void assertRejectedBeforeUpload(ResponseEntity<JsonNode> response, int status) {
    assertResponseStatus(response, status);
    verifyNoInteractions(s3);
    assertNoInquiryRows();
  }

  private void assertNoInquiryRows() {
    assertThat(jdbc.queryForObject("SELECT count(*) FROM inquiry", Long.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM inquiry_attachment", Long.class)).isZero();
  }

  private PutObjectResponse storeObject(PutObjectRequest request, RequestBody body) throws IOException {
    String versionId = UUID.randomUUID().toString();
    try (var stream = body.contentStreamProvider().newStream()) {
      uploadedObjects.put(request.key(), new UploadedObject(request, versionId, stream.readAllBytes()));
    }
    return PutObjectResponse.builder().versionId(versionId).build();
  }

  private static byte[] image(String format) throws IOException {
    var output = new ByteArrayOutputStream();
    var image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
    assertThat(ImageIO.write(image, format, output)).isTrue();
    return output.toByteArray();
  }

  private static byte[] pngWithSize(int size) throws IOException {
    byte[] png = image("png");
    byte[] textChunkType = "tEXt".getBytes(StandardCharsets.US_ASCII);
    byte[] keyword = "Comment\0".getBytes(StandardCharsets.US_ASCII);
    // 종료 청크 바로 앞에 CRC가 유효한 텍스트 청크를 넣어 정확한 용량의 PNG를 만든다.
    int chunkOverhead = 12;
    byte[] text = new byte[size - png.length - chunkOverhead];
    Arrays.fill(text, (byte) 'a');
    System.arraycopy(keyword, 0, text, 0, keyword.length);
    var crc = new CRC32();
    crc.update(textChunkType);
    crc.update(text);
    int endChunkOffset = png.length - chunkOverhead;
    return ByteBuffer.allocate(size)
        .put(png, 0, endChunkOffset)
        .putInt(text.length)
        .put(textChunkType)
        .put(text)
        .putInt((int) crc.getValue())
        .put(png, endChunkOffset, chunkOverhead)
        .array();
  }

  private static String jdbcUrl() {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  private record Attachment(String filename, byte[] bytes) {
  }

  private record SavedAttachment(String objectKey, String filename, String contentType, long sizeBytes, int order) {
  }

  private record UploadedObject(PutObjectRequest request, String versionId, byte[] bytes) {
  }
}
