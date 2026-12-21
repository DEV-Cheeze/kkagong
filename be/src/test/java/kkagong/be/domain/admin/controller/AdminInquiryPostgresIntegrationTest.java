package kkagong.be.domain.admin.controller;

import static java.util.concurrent.TimeUnit.SECONDS;
import static kkagong.be.domain.admin.entity.CaseEvidenceAudit.EvidenceType.INQUIRY_ATTACHMENT;
import static kkagong.be.domain.admin.entity.CaseEvidenceAudit.EvidenceType.INQUIRY_ORIGINAL;
import static kkagong.be.domain.admin.entity.CaseEvidenceAudit.EvidenceType.REPORT_ORIGINAL;
import static kkagong.be.domain.notification.enums.GuestNotificationType.INQUIRY_ANSWERED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.io.ByteArrayInputStream;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.Executors;
import kkagong.be.domain.admin.dto.response.AdminEvidenceRetentionListResponse;
import kkagong.be.domain.admin.dto.response.AdminEvidenceRetentionListResponse.Proposal;
import kkagong.be.domain.admin.dto.response.AdminEvidenceRetentionListResponse.Target;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.Decision;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.service.AuthService;
import kkagong.be.domain.guest.service.FocusSettlementService;
import kkagong.be.domain.guest.service.GuestDeletionService;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.domain.guest.service.InMemoryVisitStore;
import kkagong.be.domain.inquiry.enums.InquiryStatus;
import kkagong.be.domain.notification.GuestNotificationTestSupport;
import kkagong.be.domain.timer.entity.TimerDurations;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.entity.TimerState.Phase;
import kkagong.be.domain.timer.entity.TimerState.Status;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.global.exception.ErrorCode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import tools.jackson.databind.ObjectMapper;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(properties = {
    "spring.jpa.show-sql=false",
    "kkagong.guest.expiration-cleanup-cron=-",
    "kkagong.guest.access-ip-cleanup-cron=-"
})
@AutoConfigureMockMvc
@ActiveProfiles("postgresql")
@Import(GuestNotificationTestSupport.class)
@ExtendWith(OutputCaptureExtension.class)
// 테스트에서 준비한 정산 대기와 재시도 상태를 정기 작업이 바꾸지 않게 한다.
@MockitoBean(name = "focusSettlementTaskScheduler", types = TaskScheduler.class, enforceOverride = true)
@MockitoBean(name = "focusPersistenceTaskScheduler", types = TaskScheduler.class, enforceOverride = true)
class AdminInquiryPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final String SCHEMA = "admin_inquiry_test_" + UUID.randomUUID().toString().replace("-", "");
  private static final String PATH = "/api/v1/admin/inquiries";
  private static final String DOWNLOAD_PATH = PATH + "/{inquiryId}/attachments/{attachmentId}";
  private static final String ASSIGNMENT_PATH = PATH + "/{inquiryId}/assignee";
  private static final String ASSIGNEE_CANDIDATES_PATH = PATH + "/assignee-candidates";
  private static final String ANSWER_DRAFT_PATH = PATH + "/{inquiryId}/answer-draft";
  private static final String INTERNAL_MEMO_PATH = PATH + "/{inquiryId}/internal-memo";
  private static final String ANSWER_CONFIRMATION_PATH = PATH + "/{inquiryId}/answer/confirm";
  private static final String RETENTION_PROPOSAL_PATH = PATH + "/%d/retention-proposals";
  private static final String ATTACHMENT_RETENTION_PROPOSAL_PATH = PATH + "/%d/attachments/%d/retention-proposals";
  private static final String RETENTION_LIST_PATH = "/api/v1/admin/retention-proposals";
  private static final String RETENTION_DECISION_PATH = RETENTION_LIST_PATH + "/{retentionId}/decision";
  private static final String GUEST_DETAIL_PATH = "/api/v1/inquiries/{inquiryId}";
  private static final String ADMIN_AUTH_PATH = "/api/v1/admin/auth";
  private static final String ADMIN_LOGIN_ID = "inquiry-initial-admin";
  private static final String OPERATOR_PASSWORD = "inquiry-test-password";
  private static final String ATTACHMENT_BUCKET = "admin-inquiry-download-test";
  private static final String DOWNLOAD_FILENAME = "문의 화면 캡처.png";
  private static final byte[] DOWNLOAD_BYTES = Base64.getDecoder().decode(
      "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jZfkAAAAASUVORK5CYII=");
  private static final String INQUIRY_BODY = "타이머가 멈췄어요.\n재접속해도 잔여시간이 돌아오지 않아요.";
  private static final String INTERNAL_MEMO = "재접속 직전 상태 확인 중";
  private static final TimerDurations TIMER_DURATIONS = new TimerDurations(1500, 300, 900);
  private static final OffsetDateTime CREATED_AT = OffsetDateTime.parse("2026-12-15T08:30:00+09:00");

  @Autowired
  private MockMvc mvc;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @Autowired
  private GuestNotificationTestSupport notifications;

  @Autowired
  private GuestService guestService;

  @Autowired
  private GuestDeletionService guestDeletionService;

  @Autowired
  private AuthService authService;

  @Autowired
  private FocusSettlementService focusSettlement;

  @Autowired
  private InMemoryTimerStore timerStore;

  @Autowired
  private InMemoryVisitStore visitStore;

  @Autowired
  private PasswordEncoder passwordEncoder;

  @Autowired
  private OperatorAccountRepository operatorAccounts;

  @Autowired
  private ObjectMapper objectMapper;

  @MockitoBean(name = "inquiryS3Client", enforceOverride = true)
  private S3Client s3;

  @MockitoSpyBean(name = "clock")
  private Clock clock;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", AdminInquiryPostgresIntegrationTest::jdbcUrl);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
    registry.add("kkagong.admin.bootstrap.login-id", () -> ADMIN_LOGIN_ID);
    registry.add("kkagong.admin.bootstrap.password", () -> OPERATOR_PASSWORD);
    registry.add("kkagong.inquiry.s3.bucket", () -> ATTACHMENT_BUCKET);
  }

  @BeforeEach
  void clearCases() {
    transaction().executeWithoutResult(ignored -> {
      jdbc.update("DELETE FROM inquiry");
      jdbc.update("DELETE FROM report");
    });
  }

  @AfterAll
  static void dropTestSchema() {
    var cleanup = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  @DisplayName("관리자와 매니저는 문의 목록을 조회하고 운영 세션이 없으면 401을 반환한다")
  void permitsBothOperatorRolesAndRequiresAnOperatorSession() throws Exception {
    var author = signUp("문의 작성자");
    long inquiryId = insertInquiry(author.id(), "타이머 문의");
    var managerGuest = signUp("문의 매니저");
    String managerLogin = "inquiry-list-manager";
    registerManager(managerGuest.id(), managerLogin);

    var admin = login(ADMIN_LOGIN_ID);
    var manager = login(managerLogin);
    assertInquiryIds(list(admin), inquiryId)
        .andExpect(jsonPath("$.data.page").value(0))
        .andExpect(jsonPath("$.data.size").value(20))
        .andExpect(jsonPath("$.data.totalElements").value(1));
    assertInquiryIds(list(manager), inquiryId)
        .andExpect(jsonPath("$.data.inquiries[0].status").value("RECEIVED"));

    mvc.perform(get(PATH).secure(true))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value(401));
    mvc.perform(get(PATH).secure(true).cookie(author.cookie()))
        .andExpect(status().isUnauthorized());
    mvc.perform(head(PATH).secure(true).session(manager)).andExpect(status().isOk());
    mvc.perform(head(PATH).secure(true)).andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("제목, 작성자 닉네임, 문의 번호로 개별 검색하고 함께 주면 모든 조건을 적용한다")
  void matchesTitleAuthorAndInquiryIdIndividuallyAndTogether() throws Exception {
    var author = signUp("Study까공");
    var other = signUp("다른 작성자");
    long both = insertInquiry(author.id(), "Timer 시작 문의");
    long titleOnly = insertInquiry(other.id(), "Timer 종료 문의");
    long authorOnly = insertInquiry(author.id(), "휴식 설정 문의");
    var admin = login(ADMIN_LOGIN_ID);

    // 앞뒤 공백과 대소문자가 달라도 제목과 작성자 닉네임을 부분 검색할 수 있다.
    assertInquiryIds(list(admin).param("title", "  tImEr  "), titleOnly, both)
        .andExpect(jsonPath("$.data.totalElements").value(2));
    assertInquiryIds(list(admin).param("authorNickname", "  STuDy  "), authorOnly, both)
        .andExpect(jsonPath("$.data.totalElements").value(2));
    assertInquiryIds(list(admin).param("inquiryId", String.valueOf(titleOnly)), titleOnly)
        .andExpect(jsonPath("$.data.totalElements").value(1));

    assertInquiryIds(list(admin).param("title", "Timer").param("authorNickname", "Study"), both);
    assertInquiryIds(list(admin).param("title", "Timer").param("authorNickname", "Study")
        .param("inquiryId", String.valueOf(both)), both);
    assertInquiryIds(list(admin).param("title", "Timer").param("authorNickname", "Study")
        .param("inquiryId", String.valueOf(titleOnly)))
        .andExpect(jsonPath("$.data.totalElements").value(0))
        .andExpect(jsonPath("$.data.totalPages").value(0));
  }

  @Test
  @DisplayName("작성자 ID로 동명이인을 구분하고 기존 문의 검색 조건과 함께 적용한다")
  void filtersInquiriesByAuthorGuestIdEvenWhenNicknamesMatch() throws Exception {
    String nickname = "같은 닉네임";
    var author = signUp(nickname);
    var namesake = signUp(nickname);
    long first = insertInquiry(author.id(), "타이머 문의");
    long second = insertInquiry(author.id(), "휴식 문의");
    long namesakeInquiry = insertInquiry(namesake.id(), "타이머 문의");
    var admin = login(ADMIN_LOGIN_ID);
    String guestId = Long.toString(author.id());

    assertInquiryIds(list(admin).param("authorNickname", nickname), namesakeInquiry, second, first);
    assertInquiryIds(list(admin).param("guestId", guestId).param("size", "1"), second)
        .andExpect(jsonPath("$.data.totalElements").value(2));
    assertInquiryIds(list(admin).param("guestId", guestId).param("size", "1").param("page", "1"), first)
        .andExpect(jsonPath("$.data.totalElements").value(2));
    assertInquiryIds(list(admin).param("guestId", guestId).param("authorNickname", nickname)
        .param("title", "타이머").param("inquiryId", Long.toString(first)), first)
        .andExpect(jsonPath("$.data.inquiries[0].author.guestId").value(author.id()));
    assertInquiryIds(list(admin).param("guestId", guestId).param("inquiryId", Long.toString(namesakeInquiry)))
        .andExpect(jsonPath("$.data.totalElements").value(0));
  }

  @Test
  @DisplayName("목록을 ID 내림차순으로 페이지 처리하고 검색에 맞는 문의만 전체 건수에 포함한다")
  void paginatesFilteredInquiriesByDescendingId() throws Exception {
    var author = signUp("페이지 작성자");
    var other = signUp("다른 작성자");

    // 접수 시각 순서를 ID와 다르게 두고, 한 가지 검색 조건에만 맞는 문의도 넣는다.
    long first = insertInquiry(author.id(), "타이머 첫 문의", null, CREATED_AT.plusMinutes(20));
    insertInquiry(other.id(), "타이머 타인 문의");
    long second = insertInquiry(author.id(), "타이머 둘째 문의", null, CREATED_AT.plusMinutes(10));
    insertInquiry(author.id(), "다른 제목 문의");
    long third = insertInquiry(author.id(), "타이머 셋째 문의", null, CREATED_AT);
    var admin = login(ADMIN_LOGIN_ID);

    assertFilteredPage(admin, 0, third, second);
    assertFilteredPage(admin, 1, first);
    assertFilteredPage(admin, 2);
  }

  @ParameterizedTest(name = "page={0}, size={1}")
  @CsvSource({"-1,20", "0,0", "0,101"})
  @DisplayName("허용 범위를 벗어난 페이지는 400을 반환한다")
  void rejectsInvalidPage(int page, int size) throws Exception {
    mvc.perform(list(login(ADMIN_LOGIN_ID)).param("page", String.valueOf(page)).param("size", String.valueOf(size)))
        .andExpect(status().isBadRequest());
  }

  @Test
  @DisplayName("담당자 표시명은 매니저 닉네임과 관리자 표기를 반환하고 미배정은 null이다")
  void returnsAssigneeDisplayNamesAndNullWhenUnassigned() throws Exception {
    var author = signUp("문의 작성자");
    var managerGuest = signUp("운영 매니저");
    String managerLogin = "inquiry-assignee-manager";
    long managerId = registerManager(managerGuest.id(), managerLogin);
    long initialAdminId = operatorAccounts.findByLoginId(ADMIN_LOGIN_ID).orElseThrow().getOperatorId();

    long unassigned = insertInquiry(author.id(), "미배정 문의");
    long adminAssigned = insertInquiry(author.id(), "관리자 담당 문의", initialAdminId, CREATED_AT);
    long managerAssigned = insertInquiry(author.id(), "매니저 담당 문의", managerId, CREATED_AT);
    var manager = login(managerLogin);

    // 매니저의 목록에서도 본인 담당, 관리자 담당, 미배정 문의의 요약을 모두 읽을 수 있다.
    assertInquiryIds(list(manager), managerAssigned, adminAssigned, unassigned)
        .andExpect(jsonPath("$.data.inquiries[0].assignee.operatorId").value(managerId))
        .andExpect(jsonPath("$.data.inquiries[0].assignee.role").value("MANAGER"))
        .andExpect(jsonPath("$.data.inquiries[0].assignee.displayName").value("운영 매니저"))
        .andExpect(jsonPath("$.data.inquiries[0].assignee.loginId").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.data.inquiries[1].assignee.operatorId").value(initialAdminId))
        .andExpect(jsonPath("$.data.inquiries[1].assignee.role").value("ADMIN"))
        .andExpect(jsonPath("$.data.inquiries[1].assignee.displayName").value("관리자"))
        .andExpect(jsonPath("$.data.inquiries[2].assignee").value(nullValue()))
        .andExpect(jsonPath("$.data.inquiries[0].author.guestId").value(author.id()))
        .andExpect(jsonPath("$.data.inquiries[0].author.nickname").value("문의 작성자"))
        .andExpect(jsonPath("$.data.inquiries[0].body").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.data.inquiries[0].internalMemo").doesNotHaveJsonPath());
  }

  @Test
  @DisplayName("재배정 후보 GET과 HEAD는 관리자만 허용하고 매니저는 403, 미인증은 401이다")
  void requiresAdministratorSessionForAssigneeCandidates() throws Exception {
    String managerLogin = "inquiry-candidate-access-manager";
    registerManager(signUp("문의 매니저").id(), managerLogin);
    var admin = login(ADMIN_LOGIN_ID);
    var manager = login(managerLogin);

    mvc.perform(get(ASSIGNEE_CANDIDATES_PATH).secure(true).session(admin)).andExpect(status().isOk());
    mvc.perform(get(ASSIGNEE_CANDIDATES_PATH).secure(true).session(manager)).andExpect(status().isForbidden());
    mvc.perform(get(ASSIGNEE_CANDIDATES_PATH).secure(true)).andExpect(status().isUnauthorized());

    mvc.perform(head(ASSIGNEE_CANDIDATES_PATH).secure(true).session(admin)).andExpect(status().isOk());
    mvc.perform(head(ASSIGNEE_CANDIDATES_PATH).secure(true).session(manager)).andExpect(status().isForbidden());
    mvc.perform(head(ASSIGNEE_CANDIDATES_PATH).secure(true)).andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("배정 이력 없는 활성 운영자의 ID, 역할, 표시명을 반환하고 비활성 운영자는 제외한다")
  void listsEnabledAssigneeCandidatesWithoutInquiryHistory() throws Exception {
    long adminId = adminOperatorId();
    String managerNickname = "신규 매니저";
    long activeId = registerManager(signUp(managerNickname).id(), "inquiry-candidate-active-manager");
    long disabledId = registerManager(signUp("비활성 매니저").id(), "inquiry-candidate-disabled-manager");

    // 배정 여부와 계정 활성 여부를 구분하도록 비활성화할 운영자에게만 문의를 배정한다.
    insertInquiry(signUp("문의 작성자").id(), "비활성 운영자의 담당 문의", disabledId, CREATED_AT);
    transaction().executeWithoutResult(ignored -> jdbc.update(
        "UPDATE operator_account SET enabled = false WHERE id = ?", disabledId));

    var response = mvc.perform(get(ASSIGNEE_CANDIDATES_PATH).secure(true).session(login(ADMIN_LOGIN_ID)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data").isArray())
        .andReturn().getResponse();
    var candidates = objectMapper.readTree(response.getContentAsByteArray()).path("data").valueStream().toList();

    assertThat(candidates).filteredOn(candidate -> candidate.path("operatorId").asLong() == adminId)
        .singleElement().satisfies(candidate -> {
          assertThat(candidate.path("role").asString()).isEqualTo("ADMIN");
          assertThat(candidate.path("displayName").asString()).isEqualTo("관리자");
        });
    assertThat(candidates).filteredOn(candidate -> candidate.path("operatorId").asLong() == activeId)
        .singleElement().satisfies(candidate -> {
          assertThat(candidate.path("role").asString()).isEqualTo("MANAGER");
          assertThat(candidate.path("displayName").asString()).isEqualTo(managerNickname);
        });
    assertThat(candidates).noneMatch(candidate -> candidate.path("operatorId").asLong() == disabledId);
  }

  @Test
  @DisplayName("관리자와 담당 매니저만 상세를 조회할 수 있고 타 담당·미배정은 403, 미존재는 404다")
  void restrictsInquiryDetailToAdministratorAndCurrentAssignee() throws Exception {
    var author = signUp("문의 작성자");
    String assigneeLogin = "inquiry-detail-assignee";
    String otherLogin = "inquiry-detail-other";
    long assigneeId = registerManager(signUp("담당 매니저").id(), assigneeLogin);
    registerManager(signUp("다른 매니저").id(), otherLogin);
    long assigned = insertInquiry(author.id(), "배정 문의", assigneeId, CREATED_AT);
    long unassigned = insertInquiry(author.id(), "미배정 문의");

    var admin = login(ADMIN_LOGIN_ID);
    var assignee = login(assigneeLogin);
    var other = login(otherLogin);

    mvc.perform(detail(admin, assigned)).andExpect(status().isOk());
    mvc.perform(detail(assignee, assigned))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.assignee.operatorId").value(assigneeId));
    mvc.perform(detail(other, assigned))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(403));
    mvc.perform(detail(assignee, unassigned)).andExpect(status().isForbidden());
    mvc.perform(detail(assignee, Long.MAX_VALUE))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value(404));
    mvc.perform(get(PATH + "/{inquiryId}", assigned).secure(true)).andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("상세에서 문의 본문과 내부 메모, 해당 문의의 첨부 정보가 등록 순서대로 반환된다")
  void returnsDetailBodyMemoAndOrderedAttachments() throws Exception {
    var author = signUp("문의 작성자");
    long inquiryId = insertInquiry(author.id(), "첨부가 있는 문의");
    long anotherInquiry = insertInquiry(author.id(), "별도 문의");
    insertAttachment(anotherInquiry, 1, "unrelated.png", "image/png", 900);

    // 생성된 행 ID와 등록 순서가 다른 상태에서 첨부 목록을 조회한다.
    var secondAttachment = insertAttachment(inquiryId, 2, "두 번째.jpeg", "image/jpeg", 200);
    var firstAttachment = insertAttachment(inquiryId, 1, "첫 번째.png", "image/png", 100);

    mvc.perform(detail(login(ADMIN_LOGIN_ID), inquiryId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.inquiryId").value(inquiryId))
        .andExpect(jsonPath("$.data.body").value(INQUIRY_BODY))
        .andExpect(jsonPath("$.data.internalMemo").value(INTERNAL_MEMO))
        .andExpect(jsonPath("$.data.author.guestId").value(author.id()))
        .andExpect(jsonPath("$.data.assignee").value(nullValue()))
        .andExpect(jsonPath("$.data.attachments.length()").value(2))
        .andExpect(jsonPath("$.data.attachments[0].attachmentId").value(firstAttachment.id()))
        .andExpect(jsonPath("$.data.attachments[0].originalFilename").value("첫 번째.png"))
        .andExpect(jsonPath("$.data.attachments[0].contentType").value("image/png"))
        .andExpect(jsonPath("$.data.attachments[0].sizeBytes").value(100))
        .andExpect(jsonPath("$.data.attachments[0].objectKey").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.data.attachments[1].attachmentId").value(secondAttachment.id()))
        .andExpect(jsonPath("$.data.dailyFocus").value(nullValue()));
  }

  @Test
  @DisplayName("접수·처리 중·완료 상태에 따라 답변 초안과 확정 답변을 구분한다")
  void returnsDraftAndFinalReplyAccordingToInquiryStatus() throws Exception {
    var author = signUp("문의 작성자");
    long inquiryId = insertInquiry(author.id(), "답변 상태 문의");
    long adminId = adminOperatorId();
    var admin = login(ADMIN_LOGIN_ID);

    mvc.perform(detail(admin, inquiryId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("RECEIVED"))
        .andExpect(jsonPath("$.data.answerDraft").value(nullValue()))
        .andExpect(jsonPath("$.data.publicAnswer").value(nullValue()))
        .andExpect(jsonPath("$.data.answeredAt").value(nullValue()));

    var assignedAt = CREATED_AT.plusMinutes(1);
    transaction().executeWithoutResult(ignored -> jdbc.update("""
        UPDATE inquiry SET assignee_operator_id = ?, status = 'IN_PROGRESS', assigned_at = ?, public_answer = ?
        WHERE id = ?
        """, adminId, assignedAt, "잔여시간 복구 확인 중입니다.", inquiryId));
    mvc.perform(detail(admin, inquiryId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"))
        .andExpect(jsonPath("$.data.assignedAt").value(assignedAt.toInstant().toString()))
        .andExpect(jsonPath("$.data.answerDraft").value("잔여시간 복구 확인 중입니다."))
        .andExpect(jsonPath("$.data.publicAnswer").value(nullValue()))
        .andExpect(jsonPath("$.data.answeredAt").value(nullValue()));

    var answeredAt = CREATED_AT.plusMinutes(10);
    setAnswered(inquiryId, "잔여시간 복구 문제를 수정했습니다.", answeredAt);
    mvc.perform(detail(admin, inquiryId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("ANSWERED"))
        .andExpect(jsonPath("$.data.answerDraft").value(nullValue()))
        .andExpect(jsonPath("$.data.publicAnswer").value("잔여시간 복구 문제를 수정했습니다."))
        .andExpect(jsonPath("$.data.answeredAt").value(answeredAt.toInstant().toString()));
  }

  @Test
  @DisplayName("서울 자정 전후 접수일의 집중 기록과 저장 완료·대기·재시도 상태를 반환한다")
  void readsFocusForInquiryDateAcrossSeoulMidnight() throws Exception {
    long otherGuestId = signUp("다른 게스트").id();
    long guestId = signUp("문의 작성자").id();
    var midnight = OffsetDateTime.parse("2026-12-16T00:00:00+09:00");
    var beforeDate = midnight.toLocalDate().minusDays(1);
    var afterDate = midnight.toLocalDate();
    long beforeInquiry = insertInquiry(guestId, "자정 직전 문의", null, midnight.minusNanos(1_000));
    long afterInquiry = insertInquiry(guestId, "자정 접수 문의", null, midnight);
    var beforeFocus = new DailyFocusId(guestId, beforeDate);
    var afterFocus = new DailyFocusId(guestId, afterDate);
    insertDailyFocus(beforeFocus, 180_000L);
    insertDailyFocus(afterFocus, 90_000L);
    insertDailyFocus(new DailyFocusId(otherGuestId, afterDate), 600_000L);
    var admin = login(ADMIN_LOGIN_ID);

    try {
      // 정산 서비스로 자정 이후 날짜에만 30초 미저장분을 준비한다.
      long pendingMs = 30_000L;
      settleFocus(guestId, midnight.toInstant().plusSeconds(60), pendingMs);

      assertDailyFocus(admin, beforeInquiry, beforeDate, 180_000L, 180_000L, 0L, "SAVED");
      assertDailyFocus(admin, afterInquiry, afterDate, 120_000L, 90_000L, pendingMs, "PENDING");

      visitStore.recordRetryableFailure(afterFocus, Instant.now(), OptionalLong.of(pendingMs));
      assertDailyFocus(admin, afterInquiry, afterDate, 120_000L, 90_000L, pendingMs, "RETRY_PENDING");
    } finally {
      timerStore.clearGuest(guestId, () -> {
        visitStore.removePendingWritesById(afterFocus);
        visitStore.clearRetryableFailure(afterFocus);
      });
    }
  }

  @Test
  @DisplayName("관리자와 담당 매니저는 첨부를 다운로드하고 HEAD에서는 S3 호출 없이 헤더만 받는다")
  void downloadsAttachmentForAdministratorAndCurrentAssignee() throws Exception {
    var author = signUp("문의 작성자");
    String assigneeLogin = "inquiry-download-assignee";
    long assigneeId = registerManager(signUp("담당 매니저").id(), assigneeLogin);
    long inquiryId = insertInquiry(author.id(), "배정된 첨부 문의", assigneeId, CREATED_AT);
    var attachment = insertDownloadableAttachment(inquiryId);
    var sessions = List.of(login(ADMIN_LOGIN_ID), login(assigneeLogin));

    for (var session : sessions) {
      var response = mvc.perform(head(DOWNLOAD_PATH, inquiryId, attachment.id()).secure(true).session(session))
          .andExpect(status().isOk())
          .andExpect(content().bytes(new byte[0]))
          .andReturn().getResponse();
      assertDownloadHeaders(response);
    }
    verifyNoInteractions(s3);

    // 두 GET 요청에서 각각 새 스트림을 열어 실제 응답 바이트와 DB 객체 키 사용을 확인한다.
    var request = GetObjectRequest.builder().bucket(ATTACHMENT_BUCKET).key(attachment.objectKey()).build();
    var object = GetObjectResponse.builder()
        .contentType(MediaType.IMAGE_PNG_VALUE)
        .contentLength((long) DOWNLOAD_BYTES.length)
        .build();
    when(s3.getObject(request)).thenAnswer(invocation ->
        new ResponseInputStream<>(object, new ByteArrayInputStream(DOWNLOAD_BYTES)));

    for (var session : sessions) {
      var response = mvc.perform(get(DOWNLOAD_PATH, inquiryId, attachment.id()).secure(true).session(session))
          .andExpect(status().isOk())
          .andExpect(content().bytes(DOWNLOAD_BYTES))
          .andReturn().getResponse();
      assertDownloadHeaders(response);
    }
    verify(s3, times(2)).getObject(request);
    verifyNoMoreInteractions(s3);
  }

  @Test
  @DisplayName("비담당 매니저와 미배정 문의의 첨부 요청은 S3 호출 없이 403을 반환한다")
  void forbidsDownloadsForManagersWithoutAssignment() throws Exception {
    var author = signUp("문의 작성자");
    String otherLogin = "inquiry-download-other";
    long assigneeId = registerManager(signUp("담당 매니저").id(), "inquiry-download-assigned-manager");
    registerManager(signUp("다른 매니저").id(), otherLogin);
    var other = login(otherLogin);
    long assignedInquiry = insertInquiry(author.id(), "배정된 문의", assigneeId, CREATED_AT);
    long unassignedInquiry = insertInquiry(author.id(), "미배정 문의");
    var assignedAttachment = insertDownloadableAttachment(assignedInquiry);
    var unassignedAttachment = insertDownloadableAttachment(unassignedInquiry);

    mvc.perform(get(DOWNLOAD_PATH, assignedInquiry, assignedAttachment.id()).secure(true).session(other))
        .andExpect(status().isForbidden());
    mvc.perform(head(DOWNLOAD_PATH, assignedInquiry, assignedAttachment.id()).secure(true).session(other))
        .andExpect(status().isForbidden());
    mvc.perform(get(DOWNLOAD_PATH, unassignedInquiry, unassignedAttachment.id()).secure(true).session(other))
        .andExpect(status().isForbidden());
    verifyNoInteractions(s3);
  }

  @Test
  @DisplayName("운영 세션 없이 첨부를 요청하면 S3 호출 없이 401을 반환한다")
  void requiresOperatorSessionForAttachmentDownload() throws Exception {
    var author = signUp("문의 작성자");
    long inquiryId = insertInquiry(author.id(), "인증이 필요한 첨부 문의");
    var attachment = insertDownloadableAttachment(inquiryId);

    mvc.perform(get(DOWNLOAD_PATH, inquiryId, attachment.id()).secure(true)).andExpect(status().isUnauthorized());
    mvc.perform(get(DOWNLOAD_PATH, inquiryId, attachment.id()).secure(true).cookie(author.cookie()))
        .andExpect(status().isUnauthorized());
    mvc.perform(head(DOWNLOAD_PATH, inquiryId, attachment.id()).secure(true)).andExpect(status().isUnauthorized());
    verifyNoInteractions(s3);
  }

  @Test
  @DisplayName("없는 문의와 다른 문의의 첨부, 없는 첨부는 S3 호출 없이 404를 반환한다")
  void rejectsDownloadsWithMissingInquiryOrMismatchedAttachment() throws Exception {
    var author = signUp("문의 작성자");
    String assigneeLogin = "inquiry-download-scope-manager";
    long assigneeId = registerManager(signUp("담당 매니저").id(), assigneeLogin);
    long inquiryId = insertInquiry(author.id(), "조회 가능한 문의", assigneeId, CREATED_AT);
    long otherInquiry = insertInquiry(author.id(), "다른 문의");
    var otherAttachment = insertDownloadableAttachment(otherInquiry);

    for (var session : List.of(login(ADMIN_LOGIN_ID), login(assigneeLogin))) {
      mvc.perform(get(DOWNLOAD_PATH, Long.MAX_VALUE, otherAttachment.id()).secure(true).session(session))
          .andExpect(status().isNotFound());
      mvc.perform(get(DOWNLOAD_PATH, inquiryId, otherAttachment.id()).secure(true).session(session))
          .andExpect(status().isNotFound());
      mvc.perform(get(DOWNLOAD_PATH, inquiryId, Long.MAX_VALUE).secure(true).session(session))
          .andExpect(status().isNotFound());
    }
    verifyNoInteractions(s3);
  }

  @ParameterizedTest
  @EnumSource(OperatorRole.class)
  @DisplayName("관리자와 매니저가 접수 문의를 본인에게 배정하고 재요청하면 배정 시각을 유지한다")
  void assignsReceivedInquiryToSelfAndPreservesAssignedAtOnRetry(OperatorRole role) throws Exception {
    var author = signUp("문의 작성자");
    long inquiryId = insertInquiry(author.id(), "본인에게 배정할 문의");
    String loginId = role == OperatorRole.ADMIN ? ADMIN_LOGIN_ID : "inquiry-self-assign-manager";
    long operatorId = role == OperatorRole.ADMIN ? adminOperatorId()
        : registerManager(signUp("배정 매니저").id(), loginId);
    var session = login(loginId);
    var csrf = readCsrf(session);

    var first = mvc.perform(assignToSelf(session, csrf, inquiryId)).andReturn();
    Instant assignedAt = assertAssignmentResponse(first, inquiryId, operatorId);
    var expected = new StoredAssignment(InquiryStatus.IN_PROGRESS, operatorId, assignedAt);
    assertThat(readAssignment(inquiryId)).isEqualTo(expected);

    var retry = mvc.perform(assignToSelf(session, csrf, inquiryId)).andReturn();
    assertThat(assertAssignmentResponse(retry, inquiryId, operatorId)).isEqualTo(assignedAt);
    assertThat(readAssignment(inquiryId)).isEqualTo(expected);
  }

  @Test
  @DisplayName("서로 다른 운영자가 같은 문의를 동시에 배정하면 한 명만 성공하고 담당자로 저장된다")
  void persistsOnlyTheWinnerOfConcurrentSelfAssignments() throws Exception {
    var author = signUp("문의 작성자");
    long inquiryId = insertInquiry(author.id(), "동시 배정 문의");
    long adminId = adminOperatorId();
    String managerLogin = "inquiry-concurrent-assign-manager";
    long managerId = registerManager(signUp("배정 매니저").id(), managerLogin);
    var admin = login(ADMIN_LOGIN_ID);
    var manager = login(managerLogin);
    var adminRequest = assignToSelf(admin, readCsrf(admin), inquiryId);
    var managerRequest = assignToSelf(manager, readCsrf(manager), inquiryId);

    try (var executor = Executors.newFixedThreadPool(2)) {
      var requests = transaction().execute(ignored -> {
        // 테스트가 문의 행을 먼저 잠그고 두 HTTP 요청이 모두 잠금 대기에 들어간 뒤 해제한다.
        jdbc.queryForObject("SELECT id FROM inquiry WHERE id = ? FOR UPDATE", Long.class, inquiryId);
        var adminFuture = executor.submit(() -> mvc.perform(adminRequest).andReturn());
        var managerFuture = executor.submit(() -> mvc.perform(managerRequest).andReturn());
        await("두 본인 배정 요청의 문의 행 잠금 대기").pollInSameThread().atMost(10, SECONDS)
            .until(() -> countRequestsWaitingForInquiryLock() == 2L);
        return List.of(adminFuture, managerFuture);
      });

      var adminResult = requests.get(0).get(10, SECONDS);
      var managerResult = requests.get(1).get(10, SECONDS);
      int adminStatus = adminResult.getResponse().getStatus();
      int managerStatus = managerResult.getResponse().getStatus();
      assertThat(new int[]{adminStatus, managerStatus}).containsExactlyInAnyOrder(200, 409);

      boolean adminWon = adminStatus == HttpStatus.OK.value();
      long winnerId = adminWon ? adminId : managerId;
      Instant assignedAt = assertAssignmentResponse(adminWon ? adminResult : managerResult, inquiryId, winnerId);
      jsonPath("$.message").value(ErrorCode.INQUIRY_ASSIGNMENT_CONFLICT.getMessage())
          .match(adminWon ? managerResult : adminResult);
      assertThat(readAssignment(inquiryId))
          .isEqualTo(new StoredAssignment(InquiryStatus.IN_PROGRESS, winnerId, assignedAt));
    }
  }

  @Test
  @DisplayName("CSRF 토큰이 없거나 다른 세션의 토큰이면 403을 반환하고 문의를 변경하지 않는다")
  void rejectsSelfAssignmentWithoutMatchingCsrf() throws Exception {
    var author = signUp("문의 작성자");
    long inquiryId = insertInquiry(author.id(), "CSRF 검증 문의");
    var admin = login(ADMIN_LOGIN_ID);
    readCsrf(admin);
    var otherSessionCsrf = readCsrf(new MockHttpSession());

    mvc.perform(put(ASSIGNMENT_PATH, inquiryId).secure(true).session(admin))
        .andExpect(status().isForbidden());
    mvc.perform(assignToSelf(admin, otherSessionCsrf, inquiryId))
        .andExpect(status().isForbidden());
    assertThat(readAssignment(inquiryId)).isEqualTo(new StoredAssignment(InquiryStatus.RECEIVED, null, null));
  }

  @Test
  @DisplayName("없는 문의를 본인에게 배정하면 404를 반환한다")
  void rejectsSelfAssignmentForMissingInquiry() throws Exception {
    var admin = login(ADMIN_LOGIN_ID);

    mvc.perform(assignToSelf(admin, readCsrf(admin), Long.MAX_VALUE))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value(ErrorCode.INQUIRY_NOT_FOUND.getMessage()));
  }

  @Test
  @DisplayName("관리자 재배정 후 새 담당자만 상세와 첨부에 접근하고 실제 변경 한 건을 감사에 남긴다")
  void reassignsInProgressInquiryAndTransfersAccess() throws Exception {
    var author = signUp("문의 작성자");
    String previousLogin = "inquiry-reassign-previous";
    String nextLogin = "inquiry-reassign-next";
    long previousId = registerManager(signUp("이전 담당자").id(), previousLogin);
    long nextId = registerManager(signUp("새 담당자").id(), nextLogin);
    long inquiryId = insertInquiry(author.id(), "담당자를 바꿀 문의", previousId, CREATED_AT);
    var attachment = insertDownloadableAttachment(inquiryId);
    var previous = login(previousLogin);
    var next = login(nextLogin);
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    long actorId = adminOperatorId();

    mvc.perform(detail(previous, inquiryId)).andExpect(status().isOk());
    mvc.perform(detail(next, inquiryId)).andExpect(status().isForbidden());

    String reason = "담당 업무 변경";
    var response = mvc.perform(reassign(admin, csrf, inquiryId, nextId, "  " + reason + "  ")).andReturn();
    Instant changedAt = assertAssignmentResponse(response, inquiryId, nextId);

    // 재배정 커밋 후 같은 운영 세션에서 상세와 첨부에 대한 권한이 바뀌었는지 확인한다.
    mvc.perform(detail(previous, inquiryId)).andExpect(status().isForbidden());
    mvc.perform(detail(next, inquiryId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.assignee.operatorId").value(nextId))
        .andExpect(jsonPath("$.data.assignedAt").value(changedAt.toString()));
    mvc.perform(head(DOWNLOAD_PATH, inquiryId, attachment.id()).secure(true).session(previous))
        .andExpect(status().isForbidden());
    mvc.perform(head(DOWNLOAD_PATH, inquiryId, attachment.id()).secure(true).session(next))
        .andExpect(status().isOk());
    verifyNoInteractions(s3);

    var retry = mvc.perform(reassign(admin, csrf, inquiryId, nextId, reason)).andReturn();
    assertThat(assertAssignmentResponse(retry, inquiryId, nextId)).isEqualTo(changedAt);
    assertThat(readAssignment(inquiryId)).isEqualTo(new StoredAssignment(InquiryStatus.IN_PROGRESS, nextId, changedAt));
    assertThat(readReassignmentAudits(inquiryId))
        .containsExactly(new StoredReassignmentAudit(actorId, previousId, nextId, reason, changedAt));
  }

  @Test
  @DisplayName("재배정은 관리자만 가능하고 CSRF 토큰 누락과 불일치도 403을 반환한다")
  void requiresAdministratorAndMatchingCsrfForReassignment() throws Exception {
    var author = signUp("문의 작성자");
    String managerLogin = "inquiry-reassign-acting-manager";
    long managerId = registerManager(signUp("현재 담당자").id(), managerLogin);
    long inquiryId = insertInquiry(author.id(), "재배정 권한 확인 문의", managerId, CREATED_AT);
    var original = readAssignment(inquiryId);
    var manager = login(managerLogin);
    var admin = login(ADMIN_LOGIN_ID);
    long targetId = adminOperatorId();
    String reason = "인수인계";

    mvc.perform(reassign(manager, readCsrf(manager), inquiryId, targetId, reason))
        .andExpect(status().isForbidden());
    readCsrf(admin);
    mvc.perform(patchInquiry(admin, ASSIGNMENT_PATH, inquiryId, Map.of("assigneeOperatorId", targetId, "reason", reason)))
        .andExpect(status().isForbidden());
    mvc.perform(reassign(admin, readCsrf(manager), inquiryId, targetId, reason))
        .andExpect(status().isForbidden());
    assertThat(readAssignment(inquiryId)).isEqualTo(original);
    assertThat(readReassignmentAudits(inquiryId)).isEmpty();
  }

  @Test
  @DisplayName("재배정 사유를 생략하거나 공백만 보내면 400을 반환한다")
  void requiresReasonForReassignment() throws Exception {
    var author = signUp("문의 작성자");
    long previousId = registerManager(signUp("현재 담당자").id(), "inquiry-reassign-reason-manager");
    long inquiryId = insertInquiry(author.id(), "재배정 사유 확인 문의", previousId, CREATED_AT);
    var original = readAssignment(inquiryId);
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    long targetId = adminOperatorId();

    mvc.perform(patchInquiry(admin, ASSIGNMENT_PATH, inquiryId, Map.of("assigneeOperatorId", targetId))
            .header(csrf.name(), csrf.token()))
        .andExpect(status().isBadRequest());
    mvc.perform(reassign(admin, csrf, inquiryId, targetId, " \t "))
        .andExpect(status().isBadRequest());
    assertThat(readAssignment(inquiryId)).isEqualTo(original);
    assertThat(readReassignmentAudits(inquiryId)).isEmpty();
  }

  @Test
  @DisplayName("접수 상태와 답변 완료 문의의 재배정은 409이며 없는 문의는 404다")
  void restrictsReassignmentToInProgressInquiries() throws Exception {
    var author = signUp("문의 작성자");
    long previousId = registerManager(signUp("현재 담당자").id(), "inquiry-reassign-status-manager");
    long received = insertInquiry(author.id(), "접수 상태 문의");
    long answered = insertInquiry(author.id(), "답변 완료 문의", previousId, CREATED_AT);
    setAnswered(answered, "답변을 완료했습니다.", CREATED_AT.plusMinutes(2));
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    long targetId = adminOperatorId();

    for (long inquiryId : List.of(received, answered)) {
      var original = readAssignment(inquiryId);
      mvc.perform(reassign(admin, csrf, inquiryId, targetId, "담당 업무 변경"))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.message").value(ErrorCode.INQUIRY_REASSIGNMENT_CONFLICT.getMessage()));
      assertThat(readAssignment(inquiryId)).isEqualTo(original);
      assertThat(readReassignmentAudits(inquiryId)).isEmpty();
    }
    mvc.perform(reassign(admin, csrf, Long.MAX_VALUE, targetId, "담당 업무 변경"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value(ErrorCode.INQUIRY_NOT_FOUND.getMessage()));
  }

  @Test
  @DisplayName("비활성·미존재 운영자에게는 재배정할 수 없다")
  void rejectsReassignmentToInactiveOrMissingOperator() throws Exception {
    var author = signUp("문의 작성자");
    long previousId = registerManager(signUp("현재 담당자").id(), "inquiry-reassign-active-manager");
    long disabledId = registerManager(signUp("권한 회수 매니저").id(), "inquiry-reassign-disabled-manager");
    transaction().executeWithoutResult(ignored -> jdbc.update("""
        UPDATE operator_account SET enabled = false WHERE id = ?
        """, disabledId));
    long inquiryId = insertInquiry(author.id(), "담당자 활성 검증 문의", previousId, CREATED_AT);
    var original = readAssignment(inquiryId);
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);

    for (long targetId : List.of(disabledId, Long.MAX_VALUE)) {
      mvc.perform(reassign(admin, csrf, inquiryId, targetId, "담당 업무 변경"))
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.message").value(ErrorCode.INQUIRY_ASSIGNEE_NOT_FOUND.getMessage()));
    }
    assertThat(readAssignment(inquiryId)).isEqualTo(original);
    assertThat(readReassignmentAudits(inquiryId)).isEmpty();
  }

  @Test
  @DisplayName("재배정 감사의 커밋이 실패하면 문의의 담당자와 배정 시각도 롤백된다")
  void rollsBackReassignmentWhenAuditCannotCommit() throws Exception {
    var author = signUp("문의 작성자");
    long previousId = registerManager(signUp("현재 담당자").id(), "inquiry-reassign-rollback-manager");
    long inquiryId = insertInquiry(author.id(), "감사 롤백 검증 문의", previousId, CREATED_AT);
    var original = readAssignment(inquiryId);
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    long targetId = adminOperatorId();

    transaction().executeWithoutResult(ignored -> {
      // 문의 갱신과 감사 INSERT 이후 커밋에서만 실패하도록 비어 있는 테이블에 지연 FK를 건다.
      jdbc.execute("CREATE TABLE reassignment_audit_test_inquiry (inquiry_id BIGINT PRIMARY KEY)");
      jdbc.execute("""
          ALTER TABLE inquiry_reassignment_audit ADD CONSTRAINT reject_test_reassignment_audit
          FOREIGN KEY (inquiry_id) REFERENCES reassignment_audit_test_inquiry (inquiry_id)
          DEFERRABLE INITIALLY DEFERRED NOT VALID
          """);
    });
    try {
      var result = mvc.perform(reassign(admin, csrf, inquiryId, targetId, "감사 커밋 실패"))
          .andExpect(status().isInternalServerError()).andReturn();
      assertThat(result.getResolvedException()).rootCause().isInstanceOfSatisfying(SQLException.class, failure -> {
        assertThat(failure.getSQLState()).isEqualTo("23503");
        assertThat(failure.getMessage()).contains("reject_test_reassignment_audit");
      });
      assertThat(readAssignment(inquiryId)).isEqualTo(original);
      assertThat(readReassignmentAudits(inquiryId)).isEmpty();
    } finally {
      transaction().executeWithoutResult(ignored -> {
        jdbc.execute("ALTER TABLE inquiry_reassignment_audit DROP CONSTRAINT reject_test_reassignment_audit");
        jdbc.execute("DROP TABLE reassignment_audit_test_inquiry");
      });
    }
  }

  @ParameterizedTest
  @EnumSource(OperatorRole.class)
  @DisplayName("담당 운영자는 답변 초안과 내부 메모를 서로 독립적으로 저장하고 비운다")
  void savesAndClearsOnlyTheRequestedInquiryField(OperatorRole role) throws Exception {
    var author = signUp("문의 작성자");
    String loginId = role == OperatorRole.ADMIN ? ADMIN_LOGIN_ID : "inquiry-edit-assignee";
    long operatorId = role == OperatorRole.ADMIN ? adminOperatorId()
        : registerManager(signUp("현재 담당자").id(), loginId);
    long inquiryId = insertInquiry(author.id(), "초안과 메모 저장 문의", operatorId, CREATED_AT);
    var session = login(loginId);
    var csrf = readCsrf(session);
    String draft = "답변을 준비하고 있습니다.\n확인한 내용을 다시 알려드리겠습니다.";
    String memo = "재현 환경 확인\n서버 로그 검토 중";

    mvc.perform(saveAnswerDraft(session, csrf, inquiryId, draft)).andExpect(status().isOk());
    assertThat(readInquiryText(inquiryId)).isEqualTo(new StoredInquiryText(draft, INTERNAL_MEMO));

    mvc.perform(saveInternalMemo(session, csrf, inquiryId, memo)).andExpect(status().isOk());
    assertThat(readInquiryText(inquiryId)).isEqualTo(new StoredInquiryText(draft, memo));
    mvc.perform(detail(session, inquiryId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"))
        .andExpect(jsonPath("$.data.answerDraft").value(draft))
        .andExpect(jsonPath("$.data.internalMemo").value(memo))
        .andExpect(jsonPath("$.data.publicAnswer").value(nullValue()));

    mvc.perform(saveAnswerDraft(session, csrf, inquiryId, "")).andExpect(status().isOk());
    assertThat(readInquiryText(inquiryId)).isEqualTo(new StoredInquiryText(null, memo));
    mvc.perform(saveAnswerDraft(session, csrf, inquiryId, draft)).andExpect(status().isOk());
    mvc.perform(saveInternalMemo(session, csrf, inquiryId, " \t\n ")).andExpect(status().isOk());
    assertThat(readInquiryText(inquiryId)).isEqualTo(new StoredInquiryText(draft, null));
  }

  @Test
  @DisplayName("재배정 후에는 새 담당자만 초안과 내부 메모를 저장한다")
  void transfersInquiryEditingRightsOnReassignment() throws Exception {
    var author = signUp("문의 작성자");
    String previousLogin = "inquiry-edit-previous";
    String nextLogin = "inquiry-edit-next";
    long previousId = registerManager(signUp("이전 담당자").id(), previousLogin);
    long nextId = registerManager(signUp("새 담당자").id(), nextLogin);
    long inquiryId = insertInquiry(author.id(), "편집 권한 이전 문의", previousId, CREATED_AT);
    var previous = login(previousLogin);
    var previousCsrf = readCsrf(previous);
    var next = login(nextLogin);
    var nextCsrf = readCsrf(next);
    var admin = login(ADMIN_LOGIN_ID);

    String originalDraft = "기존 담당자의 초안";
    mvc.perform(saveAnswerDraft(previous, previousCsrf, inquiryId, originalDraft)).andExpect(status().isOk());
    mvc.perform(reassign(admin, readCsrf(admin), inquiryId, nextId, "담당 업무 변경")).andExpect(status().isOk());

    // 이미 로그인한 세션이라도 이전 담당자의 요청은 막고 새 담당자의 요청은 반영한다.
    mvc.perform(saveAnswerDraft(previous, previousCsrf, inquiryId, "권한 없는 초안")).andExpect(status().isForbidden());
    mvc.perform(saveInternalMemo(previous, previousCsrf, inquiryId, "권한 없는 메모")).andExpect(status().isForbidden());
    assertThat(readInquiryText(inquiryId)).isEqualTo(new StoredInquiryText(originalDraft, INTERNAL_MEMO));

    String newDraft = "새 담당자의 초안";
    String newMemo = "새 담당자의 내부 메모";
    mvc.perform(saveAnswerDraft(next, nextCsrf, inquiryId, newDraft)).andExpect(status().isOk());
    mvc.perform(saveInternalMemo(next, nextCsrf, inquiryId, newMemo)).andExpect(status().isOk());
    assertThat(readInquiryText(inquiryId)).isEqualTo(new StoredInquiryText(newDraft, newMemo));
  }

  @Test
  @DisplayName("비담당 운영자와 CSRF 토큰이 없거나 일치하지 않는 요청은 두 저장 API에서 403이다")
  void rejectsInquiryEditsWithoutAssignmentOrMatchingCsrf() throws Exception {
    var author = signUp("문의 작성자");
    String managerLogin = "inquiry-edit-csrf-manager";
    long managerId = registerManager(signUp("현재 담당자").id(), managerLogin);
    long inquiryId = insertInquiry(author.id(), "편집 권한과 CSRF 확인 문의", managerId, CREATED_AT);
    var manager = login(managerLogin);
    readCsrf(manager);
    var admin = login(ADMIN_LOGIN_ID);
    var adminCsrf = readCsrf(admin);
    var edits = Map.of(ANSWER_DRAFT_PATH, Map.of("answerDraft", "저장되면 안 되는 초안"),
        INTERNAL_MEMO_PATH, Map.of("internalMemo", "저장되면 안 되는 메모"));

    for (var edit : edits.entrySet()) {
      var path = edit.getKey();
      var body = edit.getValue();
      mvc.perform(patchInquiry(admin, path, inquiryId, body).header(adminCsrf.name(), adminCsrf.token()))
          .andExpect(status().isForbidden());
      mvc.perform(patchInquiry(manager, path, inquiryId, body)).andExpect(status().isForbidden());
      mvc.perform(patchInquiry(manager, path, inquiryId, body).header(adminCsrf.name(), adminCsrf.token()))
          .andExpect(status().isForbidden());
    }
    assertThat(readInquiryText(inquiryId)).isEqualTo(new StoredInquiryText(null, INTERNAL_MEMO));
  }

  @Test
  @DisplayName("게스트에게는 확정 답변만 공개하고 완료한 문의의 초안·메모 변경은 409로 거부한다")
  void exposesOnlyFinalAnswerAndRejectsEditsAfterCompletion() throws Exception {
    var author = signUp("문의 작성자");
    String managerLogin = "inquiry-edit-completed-manager";
    long managerId = registerManager(signUp("답변 담당자").id(), managerLogin);
    long inquiryId = insertInquiry(author.id(), "공개 답변 확인 문의", managerId, CREATED_AT);
    var session = login(managerLogin);
    var csrf = readCsrf(session);
    String draft = "운영자만 읽을 수 있는 초안";
    String memo = "운영자만 읽을 수 있는 내부 메모";

    mvc.perform(saveAnswerDraft(session, csrf, inquiryId, draft)).andExpect(status().isOk());
    mvc.perform(saveInternalMemo(session, csrf, inquiryId, memo)).andExpect(status().isOk());
    mvc.perform(get(GUEST_DETAIL_PATH, inquiryId).secure(true).cookie(author.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"))
        .andExpect(jsonPath("$.data.publicAnswer").value(nullValue()))
        .andExpect(jsonPath("$.data.answeredAt").value(nullValue()))
        .andExpect(jsonPath("$.data.answerDraft").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.data.internalMemo").doesNotHaveJsonPath());

    // 확정 상태를 DB에 준비해 편집 API의 상태 검증과 게스트 상세의 공개 범위를 확인한다.
    String finalAnswer = "확인한 문제를 수정했습니다.";
    var answeredAt = CREATED_AT.plusMinutes(10);
    setAnswered(inquiryId, finalAnswer, answeredAt);
    mvc.perform(saveAnswerDraft(session, csrf, inquiryId, "완료 후 수정 요청"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.INQUIRY_EDIT_CONFLICT.getMessage()));
    mvc.perform(saveInternalMemo(session, csrf, inquiryId, "완료 후 메모 요청"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.INQUIRY_EDIT_CONFLICT.getMessage()));
    assertThat(readInquiryText(inquiryId)).isEqualTo(new StoredInquiryText(finalAnswer, memo));

    mvc.perform(get(GUEST_DETAIL_PATH, inquiryId).secure(true).cookie(author.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("ANSWERED"))
        .andExpect(jsonPath("$.data.publicAnswer").value(finalAnswer))
        .andExpect(jsonPath("$.data.answeredAt").value(answeredAt.toInstant().toString()))
        .andExpect(jsonPath("$.data.answerDraft").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.data.internalMemo").doesNotHaveJsonPath());
  }

  @ParameterizedTest
  @EnumSource(OperatorRole.class)
  @DisplayName("확정한 답변과 완료 시각은 DB에 저장되고 재요청과 게스트 조회에 동일하게 반환된다")
  void confirmsSavedDraftAndKeepsTheSameResultOnRetry(OperatorRole role) throws Exception {
    var author = signUp("문의 작성자");
    String loginId = role == OperatorRole.ADMIN ? ADMIN_LOGIN_ID : "inquiry-answer-confirm-manager";
    long operatorId = role == OperatorRole.ADMIN ? adminOperatorId()
        : registerManager(signUp("답변 담당자").id(), loginId);
    long inquiryId = insertInquiry(author.id(), "답변 확정 문의", operatorId, CREATED_AT);
    var session = login(loginId);
    var csrf = readCsrf(session);
    String draft = "원인을 확인했습니다.\n다시 접속하면 정상적으로 사용할 수 있습니다.";
    mvc.perform(saveAnswerDraft(session, csrf, inquiryId, draft)).andExpect(status().isOk());

    mvc.perform(get(GUEST_DETAIL_PATH, inquiryId).secure(true).cookie(author.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.publicAnswer").value(nullValue()));

    var first = mvc.perform(confirmAnswer(session, csrf, inquiryId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.inquiryId").value(inquiryId))
        .andExpect(jsonPath("$.data.status").value("ANSWERED"))
        .andExpect(jsonPath("$.data.publicAnswer").value(draft))
        .andReturn().getResponse();
    var firstPayload = objectMapper.readTree(first.getContentAsByteArray());
    var answeredAt = Instant.parse(firstPayload.path("data").path("answeredAt").asString());
    var confirmed = new StoredAnswerState(InquiryStatus.ANSWERED, draft, answeredAt);
    assertThat(readAnswerState(inquiryId)).isEqualTo(confirmed);

    var retry = mvc.perform(confirmAnswer(session, csrf, inquiryId))
        .andExpect(status().isOk()).andReturn().getResponse();
    assertThat(objectMapper.readTree(retry.getContentAsByteArray())).isEqualTo(firstPayload);
    assertThat(readAnswerState(inquiryId)).isEqualTo(confirmed);
    assertThat(readInquiryText(inquiryId).internalMemo()).isEqualTo(INTERNAL_MEMO);
    notifications.assertOnlyRecipient(INQUIRY_ANSWERED, inquiryId, author.id());

    mvc.perform(get(GUEST_DETAIL_PATH, inquiryId).secure(true).cookie(author.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("ANSWERED"))
        .andExpect(jsonPath("$.data.publicAnswer").value(draft))
        .andExpect(jsonPath("$.data.answeredAt").value(answeredAt.toString()))
        .andExpect(jsonPath("$.data.answerDraft").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.data.internalMemo").doesNotHaveJsonPath());
  }

  @Test
  @DisplayName("답변 확정이 커밋에서 실패하면 기존 초안이 유지되고 답변 알림은 저장되지 않는다")
  void doesNotNotifyWhenAnswerConfirmationRollsBack() throws Exception {
    var author = signUp("답변 롤백 문의자");
    long inquiryId = insertInquiry(author.id(), "답변 롤백 문의", adminOperatorId(), CREATED_AT);
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    String draft = "확정 전 답변 초안";
    mvc.perform(saveAnswerDraft(admin, csrf, inquiryId, draft)).andExpect(status().isOk());

    notifications.rejectSourceCommit("inquiry");
    try {
      var failed = mvc.perform(confirmAnswer(admin, csrf, inquiryId))
          .andExpect(status().isInternalServerError()).andReturn();

      assertThat(failed.getResolvedException()).hasStackTraceContaining("reject_test_notification_source_commit");
      assertThat(readAnswerState(inquiryId)).isEqualTo(new StoredAnswerState(InquiryStatus.IN_PROGRESS, draft, null));
      notifications.assertNoNotification(INQUIRY_ANSWERED, author.id());
    } finally {
      notifications.restoreSourceCommit("inquiry");
    }
  }

  @Test
  @DisplayName("답변 알림의 PostgreSQL 저장이 실패해도 답변 확정은 200으로 성공한다")
  void confirmsAnswerWhenNotificationInsertFails(CapturedOutput output) throws Exception {
    var author = signUp("답변 알림 문의자");
    long inquiryId = insertInquiry(author.id(), "답변 알림 실패 문의", adminOperatorId(), CREATED_AT);
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);
    String draft = "알림 저장에 실패해도 저장될 답변";
    mvc.perform(saveAnswerDraft(admin, csrf, inquiryId, draft)).andExpect(status().isOk());

    notifications.rejectNotificationInsert(INQUIRY_ANSWERED, author.id());
    try {
      var response = mvc.perform(confirmAnswer(admin, csrf, inquiryId))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.status").value("ANSWERED"))
          .andExpect(jsonPath("$.data.publicAnswer").value(draft))
          .andReturn().getResponse();
      var answeredAt = Instant.parse(objectMapper.readTree(response.getContentAsByteArray())
          .path("data").path("answeredAt").asString());

      assertThat(readAnswerState(inquiryId)).isEqualTo(new StoredAnswerState(InquiryStatus.ANSWERED, draft, answeredAt));
      notifications.assertNoNotification(INQUIRY_ANSWERED, author.id());
      assertThat(output).contains("게스트 알림 저장 실패. guestId=" + author.id()
              + ", type=INQUIRY_ANSWERED, sourceId=" + inquiryId)
          .contains("reject_test_notification_insert");
    } finally {
      notifications.restoreNotificationInsert();
    }
  }

  @Test
  @DisplayName("초안이 없거나 공백만 저장돼 있으면 409이고 처리 중 상태를 유지한다")
  void rejectsConfirmationWithEmptyDraft() throws Exception {
    var author = signUp("문의 작성자");
    long inquiryId = insertInquiry(author.id(), "빈 초안 확인 문의", adminOperatorId(), CREATED_AT);
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);

    mvc.perform(confirmAnswer(admin, csrf, inquiryId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.INQUIRY_ANSWER_DRAFT_REQUIRED.getMessage()));
    assertThat(readAnswerState(inquiryId)).isEqualTo(new StoredAnswerState(InquiryStatus.IN_PROGRESS, null, null));

    // 기존 데이터에 공백만 담긴 초안이 있어도 확정 단계에서 차단한다.
    String blankDraft = " \t\n ";
    transaction().executeWithoutResult(ignored ->
        jdbc.update("UPDATE inquiry SET public_answer = ? WHERE id = ?", blankDraft, inquiryId));
    mvc.perform(confirmAnswer(admin, csrf, inquiryId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.INQUIRY_ANSWER_DRAFT_REQUIRED.getMessage()));
    assertThat(readAnswerState(inquiryId)).isEqualTo(new StoredAnswerState(InquiryStatus.IN_PROGRESS, blankDraft, null));
  }

  @Test
  @DisplayName("비담당 운영자와 CSRF 토큰 누락·불일치 요청은 403이고 답변을 확정하지 않는다")
  void rejectsConfirmationWithoutAssignmentOrMatchingCsrf() throws Exception {
    var author = signUp("문의 작성자");
    String managerLogin = "inquiry-answer-confirm-csrf";
    long managerId = registerManager(signUp("현재 담당자").id(), managerLogin);
    long inquiryId = insertInquiry(author.id(), "확정 권한과 CSRF 확인 문의", managerId, CREATED_AT);
    var manager = login(managerLogin);
    var managerCsrf = readCsrf(manager);
    var admin = login(ADMIN_LOGIN_ID);
    var adminCsrf = readCsrf(admin);
    String draft = "아직 확정하기 전인 답변";
    mvc.perform(saveAnswerDraft(manager, managerCsrf, inquiryId, draft)).andExpect(status().isOk());

    mvc.perform(confirmAnswer(admin, adminCsrf, inquiryId)).andExpect(status().isForbidden());
    mvc.perform(post(ANSWER_CONFIRMATION_PATH, inquiryId).secure(true).session(manager))
        .andExpect(status().isForbidden());
    mvc.perform(confirmAnswer(manager, adminCsrf, inquiryId)).andExpect(status().isForbidden());
    assertThat(readAnswerState(inquiryId)).isEqualTo(new StoredAnswerState(InquiryStatus.IN_PROGRESS, draft, null));
  }

  @Test
  @DisplayName("재배정하면 새 담당자만 이전에 작성된 초안을 확정할 수 있다")
  void transfersAnswerConfirmationRightsOnReassignment() throws Exception {
    var author = signUp("문의 작성자");
    String previousLogin = "inquiry-answer-confirm-previous";
    String nextLogin = "inquiry-answer-confirm-next";
    long previousId = registerManager(signUp("이전 담당자").id(), previousLogin);
    long nextId = registerManager(signUp("새 담당자").id(), nextLogin);
    long inquiryId = insertInquiry(author.id(), "담당자 교체 이후 확정 문의", previousId, CREATED_AT);
    var previous = login(previousLogin);
    var previousCsrf = readCsrf(previous);
    var next = login(nextLogin);
    var nextCsrf = readCsrf(next);
    var admin = login(ADMIN_LOGIN_ID);
    String draft = "이전 담당자가 남긴 답변 초안";

    mvc.perform(saveAnswerDraft(previous, previousCsrf, inquiryId, draft)).andExpect(status().isOk());
    mvc.perform(confirmAnswer(next, nextCsrf, inquiryId)).andExpect(status().isForbidden());
    mvc.perform(reassign(admin, readCsrf(admin), inquiryId, nextId, "담당 업무 변경")).andExpect(status().isOk());

    mvc.perform(confirmAnswer(previous, previousCsrf, inquiryId)).andExpect(status().isForbidden());
    assertThat(readAnswerState(inquiryId)).isEqualTo(new StoredAnswerState(InquiryStatus.IN_PROGRESS, draft, null));

    mvc.perform(confirmAnswer(next, nextCsrf, inquiryId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("ANSWERED"))
        .andExpect(jsonPath("$.data.publicAnswer").value(draft));
    // 확정된 결과의 재요청도 현재 담당자에게만 허용한다.
    mvc.perform(confirmAnswer(previous, previousCsrf, inquiryId)).andExpect(status().isForbidden());
    var storedAssignment = readAssignment(inquiryId);
    assertThat(storedAssignment.assigneeOperatorId()).isEqualTo(nextId);
    assertThat(storedAssignment.status()).isEqualTo(InquiryStatus.ANSWERED);
  }

  @Test
  @DisplayName("담당 매니저가 문의 원문과 첨부 두 파일을 각각 제안하면 201이고 중복은 409다")
  void createsIndependentRetentionProposalsForInquiryAndAttachments() throws Exception {
    long authorId = signUp("문의 작성자").id();
    String managerLogin = "inquiry-retention-proposer";
    long managerId = registerManager(signUp("보관 제안 담당").id(), managerLogin);
    long inquiryId = insertInquiry(authorId, "보관 제안 대상 문의", managerId, CREATED_AT);
    long firstAttachmentId = insertDownloadableAttachment(inquiryId).id();
    long secondAttachmentId = insertAttachment(inquiryId, 2, "추가 화면.png",
        MediaType.IMAGE_PNG_VALUE, DOWNLOAD_BYTES.length).id();
    var manager = login(managerLogin);
    var csrf = readCsrf(manager);
    String inquiryPath = RETENTION_PROPOSAL_PATH.formatted(inquiryId);
    String firstAttachmentPath = ATTACHMENT_RETENTION_PROPOSAL_PATH.formatted(inquiryId, firstAttachmentId);
    String secondAttachmentPath = ATTACHMENT_RETENTION_PROPOSAL_PATH.formatted(inquiryId, secondAttachmentId);

    // 원문과 두 파일을 개별 요청으로 제안하고 각 응답이 가리키는 DB 행을 확인한다.
    String inquiryReason = "답변 근거를 확인하기 위한 원문";
    var inquiryResult = mvc.perform(retentionProposal(manager, csrf, inquiryPath,
        Map.of("reason", " " + inquiryReason + " "))).andReturn();
    assertStoredRetentionProposal(inquiryResult, inquiryId, null, managerId, inquiryReason);

    String firstReason = "최초 오류 화면 확인";
    var firstResult = mvc.perform(retentionProposal(manager, csrf, firstAttachmentPath,
        Map.of("reason", firstReason))).andReturn();
    assertStoredRetentionProposal(firstResult, null, firstAttachmentId, managerId, firstReason);

    String secondReason = "재접속 이후 화면 확인";
    var secondResult = mvc.perform(retentionProposal(manager, csrf, secondAttachmentPath,
        Map.of("reason", secondReason))).andReturn();
    assertStoredRetentionProposal(secondResult, null, secondAttachmentId, managerId, secondReason);

    String proposalsQuery = "SELECT * FROM case_evidence_retention ORDER BY id";
    var beforeDuplicates = jdbc.queryForList(proposalsQuery);
    assertThat(beforeDuplicates).hasSize(3);
    for (String path : List.of(inquiryPath, firstAttachmentPath, secondAttachmentPath)) {
      mvc.perform(retentionProposal(manager, csrf, path, Map.of("reason", "새로 보낸 사유")))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.message").value(ErrorCode.CASE_EVIDENCE_RETENTION_PROPOSAL_EXISTS.getMessage()));
    }
    assertThat(jdbc.queryForList(proposalsQuery)).isEqualTo(beforeDuplicates);
    assertThat(readAssignment(inquiryId).status()).isEqualTo(InquiryStatus.IN_PROGRESS);
  }

  @Test
  @DisplayName("보관 제안 목록 GET과 HEAD는 인증된 관리자에게만 허용한다")
  void requiresAdministratorToReadPendingRetentionProposals() throws Exception {
    String managerLogin = "retention-list-manager";
    registerManager(signUp("보관 제안 담당").id(), managerLogin);
    var manager = login(managerLogin);
    var admin = login(ADMIN_LOGIN_ID);
    for (HttpMethod method : List.of(HttpMethod.GET, HttpMethod.HEAD)) {
      mvc.perform(request(method, RETENTION_LIST_PATH).secure(true)).andExpect(status().isUnauthorized());
      mvc.perform(request(method, RETENTION_LIST_PATH).secure(true).session(manager)).andExpect(status().isForbidden());
      mvc.perform(request(method, RETENTION_LIST_PATH).secure(true).session(admin)).andExpect(status().isOk());
    }
    mvc.perform(get(RETENTION_LIST_PATH).secure(true).session(admin).param("size", "101"))
        .andExpect(status().isBadRequest());
  }

  @Test
  @DisplayName("관리자 보관 제안 목록은 결정 대기 중인 문의·첨부·신고를 최신순으로 반환한다")
  void listsOnlyAvailablePendingRetentionProposals() throws Exception {
    String managerLogin = "retention-list-proposer";
    long managerId = registerManager(signUp("보관 제안 담당").id(), managerLogin);
    long authorId = signUp("자료 작성자").id();
    long inquiryId = insertInquiry(authorId, "보관 검토 문의", managerId, CREATED_AT);
    long attachmentId = insertDownloadableAttachment(inquiryId).id();
    long decidedFileId = insertAttachment(inquiryId, 2, "승인.png", MediaType.IMAGE_PNG_VALUE, DOWNLOAD_BYTES.length).id();
    long rejectedFileId = insertAttachment(inquiryId, 3, "반려.png", MediaType.IMAGE_PNG_VALUE, DOWNLOAD_BYTES.length).id();
    long purgedInquiryId = insertInquiry(authorId, "파기될 문의", managerId, CREATED_AT);
    long reportTargetId = signUp("신고 대상").id();
    long reportId = transaction().execute(ignored -> jdbc.queryForObject("""
        INSERT INTO report (reporter_guest_id, target_guest_id, assignee_operator_id, type, status,
            occurred_at, target_nickname, assigned_at)
        VALUES (?, ?, ?, 'BUG_ABUSE', 'UNDER_REVIEW', ?, '신고 대상', ?) RETURNING id
        """, Long.class, authorId, reportTargetId, managerId, CREATED_AT, CREATED_AT));
    var manager = login(managerLogin);
    var csrf = readCsrf(manager);
    var admin = login(ADMIN_LOGIN_ID);
    var adminCsrf = readCsrf(admin);

    String inquiryReason = "답변 근거인 문의 원문";
    String attachmentReason = "재현 화면 보관";
    String reportReason = "신고 판단 근거 보관";
    long inquiryProposal = createRetentionProposal(manager, csrf, RETENTION_PROPOSAL_PATH.formatted(inquiryId), inquiryReason);
    long attachmentProposal = createRetentionProposal(manager, csrf,
        ATTACHMENT_RETENTION_PROPOSAL_PATH.formatted(inquiryId, attachmentId), attachmentReason);
    long reportProposal = createRetentionProposal(manager, csrf,
        "/api/v1/admin/reports/" + reportId + "/retention-proposals", reportReason);
    long approvedProposal = createRetentionProposal(manager, csrf,
        ATTACHMENT_RETENTION_PROPOSAL_PATH.formatted(inquiryId, decidedFileId));
    long rejectedProposal = createRetentionProposal(manager, csrf,
        ATTACHMENT_RETENTION_PROPOSAL_PATH.formatted(inquiryId, rejectedFileId));
    createRetentionProposal(manager, csrf, RETENTION_PROPOSAL_PATH.formatted(purgedInquiryId));
    mvc.perform(decideRetention(admin, adminCsrf, approvedProposal, Decision.APPROVED, "필수 자료")).andExpect(status().isOk());
    mvc.perform(decideRetention(admin, adminCsrf, rejectedProposal, Decision.REJECTED, "중복 자료")).andExpect(status().isOk());

    // 제안 ID와 시각 순서를 다르게 두고, 시각이 같을 때는 더 큰 ID가 먼저 오는지 검증한다.
    var newest = CREATED_AT.plusHours(1);
    transaction().executeWithoutResult(ignored -> {
      jdbc.update("UPDATE case_evidence_retention SET proposed_at = ? WHERE id IN (?, ?)",
          newest, inquiryProposal, attachmentProposal);
      jdbc.update("UPDATE case_evidence_retention SET proposed_at = ? WHERE id = ?", CREATED_AT, reportProposal);
      jdbc.update("""
          UPDATE inquiry SET status = 'ANSWERED', guest_id = NULL, title = NULL, body = NULL,
              answered_at = ?, original_purged_at = ? WHERE id = ?
          """, newest, newest, purgedInquiryId);
    });

    assertThat(readPendingRetentions(admin, 0, 2)).isEqualTo(new AdminEvidenceRetentionListResponse(List.of(
        new Proposal(attachmentProposal, new Target(INQUIRY_ATTACHMENT, inquiryId, attachmentId), attachmentReason, newest.toInstant()),
        new Proposal(inquiryProposal, new Target(INQUIRY_ORIGINAL, inquiryId, inquiryId), inquiryReason, newest.toInstant())
    ), 0, 2, 3, 2));
    assertThat(readPendingRetentions(admin, 1, 2)).isEqualTo(new AdminEvidenceRetentionListResponse(List.of(
        new Proposal(reportProposal, new Target(REPORT_ORIGINAL, reportId, reportId), reportReason, CREATED_AT.toInstant())
    ), 1, 2, 3, 2));
  }

  @Test
  @DisplayName("문의와 첨부 제안은 담당 매니저·유효한 CSRF·비어 있지 않은 사유를 요구한다")
  void validatesInquiryAndAttachmentRetentionProposals() throws Exception {
    long authorId = signUp("문의 작성자").id();
    String managerLogin = "inquiry-retention-owner";
    String otherLogin = "inquiry-retention-other";
    long managerId = registerManager(signUp("현재 담당자").id(), managerLogin);
    registerManager(signUp("비담당 매니저").id(), otherLogin);
    long inquiryId = insertInquiry(authorId, "매니저 담당 문의", managerId, CREATED_AT);
    long attachmentId = insertDownloadableAttachment(inquiryId).id();
    long adminInquiryId = insertInquiry(authorId, "관리자 담당 문의", adminOperatorId(), CREATED_AT);
    long adminAttachmentId = insertDownloadableAttachment(adminInquiryId).id();
    var manager = login(managerLogin);
    var managerCsrf = readCsrf(manager);
    var other = login(otherLogin);
    var otherCsrf = readCsrf(other);
    var admin = login(ADMIN_LOGIN_ID);
    var adminCsrf = readCsrf(admin);
    var body = Map.of("reason", "처리 근거를 보관하기 위한 제안");

    // 담당 관리자의 요청으로 제안의 매니저 권한 조건을 검증한다.
    for (String path : List.of(RETENTION_PROPOSAL_PATH.formatted(adminInquiryId),
        ATTACHMENT_RETENTION_PROPOSAL_PATH.formatted(adminInquiryId, adminAttachmentId))) {
      mvc.perform(retentionProposal(admin, adminCsrf, path, body)).andExpect(status().isForbidden());
    }
    List<Map<String, String>> invalidBodies = List.of(Map.of(), Map.of("reason", " \t "));
    for (String path : List.of(RETENTION_PROPOSAL_PATH.formatted(inquiryId),
        ATTACHMENT_RETENTION_PROPOSAL_PATH.formatted(inquiryId, attachmentId))) {
      mvc.perform(retentionProposal(other, otherCsrf, path, body)).andExpect(status().isForbidden());
      mvc.perform(retentionProposal(manager, path, body)).andExpect(status().isForbidden());
      mvc.perform(retentionProposal(manager, adminCsrf, path, body)).andExpect(status().isForbidden());
      for (var invalidBody : invalidBodies) {
        mvc.perform(retentionProposal(manager, managerCsrf, path, invalidBody)).andExpect(status().isBadRequest());
      }
    }
    assertThat(jdbc.queryForObject("SELECT count(*) FROM case_evidence_retention", Long.class)).isZero();
  }

  @Test
  @DisplayName("같은 매니저가 담당해도 다른 문의의 첨부를 지정하면 404이고 제안이 저장되지 않는다")
  void rejectsRetentionProposalForAttachmentOfAnotherInquiry() throws Exception {
    long authorId = signUp("문의 작성자").id();
    String managerLogin = "inquiry-retention-attachment-owner";
    long managerId = registerManager(signUp("현재 담당자").id(), managerLogin);
    long inquiryId = insertInquiry(authorId, "보관 제안 대상 문의", managerId, CREATED_AT);
    long otherInquiryId = insertInquiry(authorId, "첨부가 있는 다른 문의", managerId, CREATED_AT);
    long attachmentId = insertDownloadableAttachment(otherInquiryId).id();
    var manager = login(managerLogin);
    var csrf = readCsrf(manager);

    mvc.perform(retentionProposal(manager, csrf, ATTACHMENT_RETENTION_PROPOSAL_PATH.formatted(inquiryId, attachmentId),
            Map.of("reason", "문의에 속한 파일 확인")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value(ErrorCode.INQUIRY_ATTACHMENT_NOT_FOUND.getMessage()));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM case_evidence_retention", Long.class)).isZero();
  }

  @ParameterizedTest
  @EnumSource(value = Decision.class, names = {"APPROVED", "REJECTED"})
  @DisplayName("문의 원문·첨부를 각각 결정하고 답변 완료 시 승인된 자료에만 90일 기한을 저장한다")
  void decidesInquiryEvidenceAndRecordsDeadlinesWhenAnswered(Decision inquiryDecision) throws Exception {
    String managerLogin = "inquiry-retention-decision-" + inquiryDecision.name();
    long managerId = registerManager(signUp("보관 제안 담당").id(), managerLogin);
    long inquiryId = insertInquiry(signUp("문의 작성자").id(), "보관 결정을 검증할 문의", managerId, CREATED_AT);
    long firstFileId = insertDownloadableAttachment(inquiryId).id();
    long secondFileId = insertAttachment(inquiryId, 2, "중복 화면.png",
        MediaType.IMAGE_PNG_VALUE, DOWNLOAD_BYTES.length).id();
    long thirdFileId = insertAttachment(inquiryId, 3, "추가 화면.png",
        MediaType.IMAGE_PNG_VALUE, DOWNLOAD_BYTES.length).id();
    var manager = login(managerLogin);
    var managerCsrf = readCsrf(manager);
    var admin = login(ADMIN_LOGIN_ID);
    var adminCsrf = readCsrf(admin);
    long adminId = adminOperatorId();

    long originalProposalId = createRetentionProposal(manager, managerCsrf, RETENTION_PROPOSAL_PATH.formatted(inquiryId));
    long firstProposalId = createRetentionProposal(manager, managerCsrf,
        ATTACHMENT_RETENTION_PROPOSAL_PATH.formatted(inquiryId, firstFileId));
    long secondProposalId = createRetentionProposal(manager, managerCsrf,
        ATTACHMENT_RETENTION_PROPOSAL_PATH.formatted(inquiryId, secondFileId));
    long thirdProposalId = createRetentionProposal(manager, managerCsrf,
        ATTACHMENT_RETENTION_PROPOSAL_PATH.formatted(inquiryId, thirdFileId));

    String originalReason = "문의 원문 검토 결과";
    var original = assertRetentionDecision(mvc.perform(decideRetention(admin, adminCsrf, originalProposalId,
        inquiryDecision, " " + originalReason + " ")).andReturn(), originalProposalId, inquiryDecision,
        adminId, originalReason, null);
    String firstReason = "답변 근거 화면 보관";
    var first = assertRetentionDecision(mvc.perform(decideRetention(admin, adminCsrf, firstProposalId,
        Decision.APPROVED, firstReason)).andReturn(), firstProposalId, Decision.APPROVED, adminId, firstReason, null);
    String secondReason = "중복된 화면이라 반려";
    var second = assertRetentionDecision(mvc.perform(decideRetention(admin, adminCsrf, secondProposalId,
        Decision.REJECTED, secondReason)).andReturn(), secondProposalId, Decision.REJECTED, adminId, secondReason, null);
    assertThat(readAssignment(inquiryId).status()).isEqualTo(InquiryStatus.IN_PROGRESS);

    String proposalsQuery = "SELECT * FROM case_evidence_retention ORDER BY id";
    var beforeDuplicate = jdbc.queryForList(proposalsQuery);
    mvc.perform(decideRetention(admin, adminCsrf, originalProposalId, inquiryDecision, " " + originalReason + " "))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.CASE_EVIDENCE_RETENTION_ALREADY_DECIDED.getMessage()));
    mvc.perform(decideRetention(admin, adminCsrf, secondProposalId, Decision.APPROVED, "반려 후 새 승인 시도"))
        .andExpect(status().isConflict());
    assertThat(jdbc.queryForList(proposalsQuery)).isEqualTo(beforeDuplicate);

    mvc.perform(saveAnswerDraft(manager, managerCsrf, inquiryId, "문의에 대한 확정 답변")).andExpect(status().isOk());
    mvc.perform(confirmAnswer(manager, managerCsrf, inquiryId)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value(InquiryStatus.ANSWERED.name()));
    Instant purgeAt = readAnswerState(inquiryId).answeredAt().plus(Duration.ofDays(90));
    assertThat(readRetentionDecision(originalProposalId))
        .isEqualTo(original.withPurgeAt(inquiryDecision == Decision.APPROVED ? purgeAt : null));
    assertThat(readRetentionDecision(firstProposalId)).isEqualTo(first.withPurgeAt(purgeAt));
    assertThat(readRetentionDecision(secondProposalId)).isEqualTo(second);
    assertThat(readRetentionDecision(thirdProposalId))
        .isEqualTo(new StoredRetentionDecision(Decision.PROPOSED, null, null, null, null));

    // 완료된 문의의 나머지 첨부를 승인해도 기존 답변 완료 시각으로 기한을 계산한다.
    String thirdReason = "답변 보완 근거 화면 보관";
    assertRetentionDecision(mvc.perform(decideRetention(admin, adminCsrf, thirdProposalId,
        Decision.APPROVED, thirdReason)).andReturn(), thirdProposalId, Decision.APPROVED, adminId, thirdReason, purgeAt);
  }

  @Test
  @DisplayName("보관 승인·반려는 관리자 세션과 유효한 CSRF, 비어 있지 않은 사유를 요구한다")
  void requiresAdministratorCsrfAndReasonForRetentionDecisions() throws Exception {
    String managerLogin = "inquiry-retention-decision-protection";
    long managerId = registerManager(signUp("보관 제안 담당").id(), managerLogin);
    long inquiryId = insertInquiry(signUp("문의 작성자").id(), "보관 결정 권한을 검증할 문의", managerId, CREATED_AT);
    var manager = login(managerLogin);
    var managerCsrf = readCsrf(manager);
    long retentionId = createRetentionProposal(manager, managerCsrf, RETENTION_PROPOSAL_PATH.formatted(inquiryId));
    var admin = login(ADMIN_LOGIN_ID);
    var adminCsrf = readCsrf(admin);
    var anonymous = new MockHttpSession();
    var anonymousCsrf = readCsrf(anonymous);
    String proposalQuery = "SELECT * FROM case_evidence_retention WHERE id = ?";
    var original = jdbc.queryForMap(proposalQuery, retentionId);

    for (Decision decision : List.of(Decision.APPROVED, Decision.REJECTED)) {
      String reason = "보관 결정 사유";
      mvc.perform(decideRetention(manager, managerCsrf, retentionId, decision, reason)).andExpect(status().isForbidden());
      mvc.perform(decideRetention(anonymous, anonymousCsrf, retentionId, decision, reason))
          .andExpect(status().isUnauthorized());
      mvc.perform(retentionDecision(retentionId, Map.of("decision", decision.name(), "reason", reason)).session(admin))
          .andExpect(status().isForbidden());
      mvc.perform(decideRetention(admin, managerCsrf, retentionId, decision, reason)).andExpect(status().isForbidden());
      mvc.perform(retentionDecision(retentionId, Map.of("decision", decision.name())).session(admin)
              .header(adminCsrf.name(), adminCsrf.token()))
          .andExpect(status().isBadRequest());
      mvc.perform(decideRetention(admin, adminCsrf, retentionId, decision, " \t ")).andExpect(status().isBadRequest());
    }
    assertThat(jdbc.queryForMap(proposalQuery, retentionId)).isEqualTo(original);
  }

  @ParameterizedTest
  @EnumSource(value = Decision.class, names = {"APPROVED", "REJECTED"})
  @DisplayName("삭제 계정의 완료 문의는 현재 담당자와 관리자에게 승인 원문·첨부만 파기 기한 직전까지 제공한다")
  void limitsInquiryEvidenceAndDownloadsToApprovedMaterialBeforePurgeAt(Decision originalDecision) throws Exception {
    var author = signUp("보관 문의 작성자");
    String previousLogin = "inquiry-retained-previous-" + originalDecision.name();
    String currentLogin = "inquiry-retained-current-" + originalDecision.name();
    long previousId = registerManager(signUp("이전 담당자").id(), previousLogin);
    long currentId = registerManager(signUp("현재 담당자").id(), currentLogin);
    String title = "보관 원문과 첨부를 검증할 문의";
    long inquiryId = insertInquiry(author.id(), title, previousId, CREATED_AT);
    var approvedFile = insertDownloadableAttachment(inquiryId);
    var rejectedFile = insertAttachment(inquiryId, 2, "반려 화면.png", MediaType.IMAGE_PNG_VALUE, DOWNLOAD_BYTES.length);
    var previous = login(previousLogin);
    var previousCsrf = readCsrf(previous);
    var current = login(currentLogin);
    var currentCsrf = readCsrf(current);
    var admin = login(ADMIN_LOGIN_ID);
    var adminCsrf = readCsrf(admin);

    doReturn(CREATED_AT.plusMinutes(1).toInstant()).when(clock).instant();
    long originalRetention = createRetentionProposal(previous, previousCsrf, RETENTION_PROPOSAL_PATH.formatted(inquiryId));
    long approvedRetention = createRetentionProposal(previous, previousCsrf,
        ATTACHMENT_RETENTION_PROPOSAL_PATH.formatted(inquiryId, approvedFile.id()));
    long rejectedRetention = createRetentionProposal(previous, previousCsrf,
        ATTACHMENT_RETENTION_PROPOSAL_PATH.formatted(inquiryId, rejectedFile.id()));
    mvc.perform(decideRetention(admin, adminCsrf, originalRetention, originalDecision, "문의 원문 검토"))
        .andExpect(status().isOk());
    mvc.perform(decideRetention(admin, adminCsrf, approvedRetention, Decision.APPROVED, "응답 근거 화면 보관"))
        .andExpect(status().isOk());
    mvc.perform(decideRetention(admin, adminCsrf, rejectedRetention, Decision.REJECTED, "중복 자료 반려"))
        .andExpect(status().isOk());
    mvc.perform(reassign(admin, adminCsrf, inquiryId, currentId, "담당 업무 변경")).andExpect(status().isOk());

    Instant answeredAt = CREATED_AT.plusMinutes(2).toInstant();
    Instant purgeAt = answeredAt.plus(Duration.ofDays(90));
    String answer = "문의에 대한 확정 답변";
    doReturn(answeredAt).when(clock).instant();
    mvc.perform(saveAnswerDraft(current, currentCsrf, inquiryId, answer)).andExpect(status().isOk());
    mvc.perform(confirmAnswer(current, currentCsrf, inquiryId)).andExpect(status().isOk());
    assertThat(readRetentionDecision(approvedRetention).purgeAt()).isEqualTo(purgeAt);
    assertThat(guestDeletionService.deleteGuest(author.id())).isTrue();

    // 제안을 올린 이전 담당자는 열람할 수 없고, 반려한 파일은 권한이 있어도 열 수 없다.
    doReturn(purgeAt.minusNanos(1)).when(clock).instant();
    mvc.perform(detail(previous, inquiryId)).andExpect(status().isForbidden());
    mvc.perform(get(DOWNLOAD_PATH, inquiryId, approvedFile.id()).secure(true).session(previous))
        .andExpect(status().isForbidden());
    mvc.perform(head(DOWNLOAD_PATH, inquiryId, approvedFile.id()).secure(true).session(previous))
        .andExpect(status().isForbidden());
    boolean originalApproved = originalDecision == Decision.APPROVED;
    for (var session : List.of(admin, current)) {
      mvc.perform(detail(session, inquiryId))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.author").value(nullValue()))
          .andExpect(jsonPath("$.data.answeredAt").value(answeredAt.toString()))
          .andExpect(jsonPath("$.data.title").value(originalApproved ? title : null))
          .andExpect(jsonPath("$.data.body").value(originalApproved ? INQUIRY_BODY : null))
          .andExpect(jsonPath("$.data.publicAnswer").value(originalApproved ? answer : null))
          .andExpect(jsonPath("$.data.internalMemo").value(originalApproved ? INTERNAL_MEMO : null))
          .andExpect(jsonPath("$.data.attachments.length()").value(1))
          .andExpect(jsonPath("$.data.attachments[0].attachmentId").value(approvedFile.id()));
      assertHiddenAttachment(session, inquiryId, rejectedFile.id());
      var headers = mvc.perform(head(DOWNLOAD_PATH, inquiryId, approvedFile.id()).secure(true).session(session))
          .andExpect(status().isOk()).andExpect(content().bytes(new byte[0])).andReturn().getResponse();
      assertDownloadHeaders(headers);
    }
    // 계정 삭제가 시작한 S3 파기 작업과 별개로 다운로드 객체를 읽지 않았는지 확인한다.
    verify(s3, never()).getObject(any(GetObjectRequest.class));

    var request = GetObjectRequest.builder().bucket(ATTACHMENT_BUCKET).key(approvedFile.objectKey()).build();
    var object = GetObjectResponse.builder().contentLength((long) DOWNLOAD_BYTES.length).build();
    when(s3.getObject(request)).thenAnswer(ignored -> new ResponseInputStream<>(object, new ByteArrayInputStream(DOWNLOAD_BYTES)));
    for (var session : List.of(admin, current)) {
      mvc.perform(get(DOWNLOAD_PATH, inquiryId, approvedFile.id()).secure(true).session(session))
          .andExpect(status().isOk()).andExpect(content().bytes(DOWNLOAD_BYTES));
    }
    verify(s3, times(2)).getObject(request);

    // 정확히 기한에 도달하면 사건 메타데이터만 반환하고 GET·HEAD 모두 객체를 요청하지 않는다.
    doReturn(purgeAt).when(clock).instant();
    for (var session : List.of(admin, current)) {
      mvc.perform(detail(session, inquiryId))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.inquiryId").value(inquiryId))
          .andExpect(jsonPath("$.data.status").value(InquiryStatus.ANSWERED.name()))
          .andExpect(jsonPath("$.data.answeredAt").value(answeredAt.toString()))
          .andExpect(jsonPath("$.data.title").value(nullValue()))
          .andExpect(jsonPath("$.data.body").value(nullValue()))
          .andExpect(jsonPath("$.data.publicAnswer").value(nullValue()))
          .andExpect(jsonPath("$.data.internalMemo").value(nullValue()))
          .andExpect(jsonPath("$.data.attachments.length()").value(0));
      assertHiddenAttachment(session, inquiryId, approvedFile.id());
    }
    mvc.perform(confirmAnswer(current, currentCsrf, inquiryId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.answeredAt").value(answeredAt.toString()))
        .andExpect(jsonPath("$.data.publicAnswer").value(nullValue()));
    verify(s3, times(2)).getObject(any(GetObjectRequest.class));
    verify(s3, never()).headObject(any(HeadObjectRequest.class));
  }

  @Test
  @DisplayName("삭제된 문의 작성자의 제목·프로필은 목록과 검색에서 가리고 문의 번호로는 찾을 수 있다")
  void omitsDeletedInquiryAuthorAndTitleFromListsAndSearch() throws Exception {
    String nickname = "공통 문의 작성자";
    var deleted = signUp(nickname);
    var active = signUp(nickname);
    long adminId = adminOperatorId();
    String title = "공통 문의 작성자의 제목";
    long deletedInquiry = insertInquiry(deleted.id(), title, adminId, CREATED_AT);
    long activeInquiry = insertInquiry(active.id(), title, adminId, CREATED_AT);
    var answeredAt = CREATED_AT.plusMinutes(2);
    setAnswered(deletedInquiry, "처리 완료 답변", answeredAt);
    var admin = login(ADMIN_LOGIN_ID);

    assertInquiryIds(list(admin).param("title", title).param("authorNickname", nickname), activeInquiry, deletedInquiry);
    assertThat(guestDeletionService.deleteGuest(deleted.id())).isTrue();

    assertInquiryIds(list(admin).param("inquiryId", Long.toString(deletedInquiry)), deletedInquiry)
        .andExpect(jsonPath("$.data.inquiries[0].accountDeleted").value(true))
        .andExpect(jsonPath("$.data.inquiries[0].answeredAt").value(answeredAt.toInstant().toString()))
        .andExpect(jsonPath("$.data.inquiries[0].title").value(nullValue()))
        .andExpect(jsonPath("$.data.inquiries[0].author").value(nullValue()));
    assertInquiryIds(list(admin).param("title", title), activeInquiry)
        .andExpect(jsonPath("$.data.inquiries[0].author.guestId").value(active.id()));
    assertInquiryIds(list(admin).param("authorNickname", nickname), activeInquiry)
        .andExpect(jsonPath("$.data.inquiries[0].author.nickname").value(nickname));
    assertInquiryIds(list(admin).param("guestId", Long.toString(deleted.id())))
        .andExpect(jsonPath("$.data.totalElements").value(0));
    assertInquiryIds(list(admin).param("title", title).param("size", "1").param("page", "1"))
        .andExpect(jsonPath("$.data.totalElements").value(1));
  }

  private void assertHiddenAttachment(MockHttpSession session, long inquiryId, long attachmentId) throws Exception {
    mvc.perform(get(DOWNLOAD_PATH, inquiryId, attachmentId).secure(true).session(session))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value(ErrorCode.INQUIRY_ATTACHMENT_NOT_FOUND.getMessage()));
    mvc.perform(head(DOWNLOAD_PATH, inquiryId, attachmentId).secure(true).session(session))
        .andExpect(status().isNotFound());
  }

  private long createRetentionProposal(MockHttpSession session, CsrfHeader csrf, String path) throws Exception {
    return createRetentionProposal(session, csrf, path, "사건 처리 근거를 확인하기 위한 제안");
  }

  private long createRetentionProposal(MockHttpSession session, CsrfHeader csrf, String path, String reason) throws Exception {
    var response = mvc.perform(retentionProposal(session, csrf, path, Map.of("reason", reason)))
        .andExpect(status().isCreated()).andReturn().getResponse();
    return objectMapper.readTree(response.getContentAsByteArray()).path("data").path("retentionId").asLong();
  }

  private AdminEvidenceRetentionListResponse readPendingRetentions(MockHttpSession admin, int page, int size) throws Exception {
    var response = mvc.perform(get(RETENTION_LIST_PATH).secure(true).session(admin)
            .param("page", Integer.toString(page)).param("size", Integer.toString(size)))
        .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andReturn().getResponse();
    return objectMapper.treeToValue(objectMapper.readTree(response.getContentAsByteArray()).path("data"),
        AdminEvidenceRetentionListResponse.class);
  }

  private MockHttpServletRequestBuilder retentionDecision(long retentionId, Map<String, ?> body) {
    return post(RETENTION_DECISION_PATH, retentionId).secure(true).contentType(MediaType.APPLICATION_JSON)
        .content(objectMapper.writeValueAsString(body));
  }

  private MockHttpServletRequestBuilder decideRetention(MockHttpSession session, CsrfHeader csrf, long retentionId,
      Decision decision, String reason) {
    return retentionDecision(retentionId, Map.of("decision", decision.name(), "reason", reason))
        .session(session).header(csrf.name(), csrf.token());
  }

  private StoredRetentionDecision assertRetentionDecision(MvcResult result, long retentionId, Decision decision,
      long adminId, String reason, Instant purgeAt) throws Exception {
    status().isOk().match(result);
    jsonPath("$.code").value(200).match(result);
    jsonPath("$.data.retentionId").value(retentionId).match(result);
    jsonPath("$.data.decision").value(decision.name()).match(result);
    jsonPath("$.data.decidedByOperatorId").value(adminId).match(result);
    jsonPath("$.data.decisionReason").value(reason).match(result);
    if (purgeAt == null) {
      jsonPath("$.data.purgeAt").value(nullValue()).match(result);
    } else {
      jsonPath("$.data.purgeAt").value(purgeAt.toString()).match(result);
    }
    var data = objectMapper.readTree(result.getResponse().getContentAsByteArray()).path("data");
    var expected = new StoredRetentionDecision(decision, adminId, reason,
        Instant.parse(data.path("decidedAt").asString()), purgeAt);
    assertThat(readRetentionDecision(retentionId)).isEqualTo(expected);
    return expected;
  }

  private StoredRetentionDecision readRetentionDecision(long retentionId) {
    return jdbc.queryForObject("""
        SELECT decision, decided_by_operator_id, decision_reason, decided_at, purge_at
        FROM case_evidence_retention WHERE id = ?
        """, (row, index) -> {
      var decidedAt = row.getObject("decided_at", OffsetDateTime.class);
      var purgeAt = row.getObject("purge_at", OffsetDateTime.class);
      return new StoredRetentionDecision(Decision.valueOf(row.getString("decision")),
          row.getObject("decided_by_operator_id", Long.class), row.getString("decision_reason"),
          decidedAt == null ? null : decidedAt.toInstant(), purgeAt == null ? null : purgeAt.toInstant());
    }, retentionId);
  }

  private MockHttpServletRequestBuilder retentionProposal(MockHttpSession session, String path, Map<String, ?> body) {
    return post(path).secure(true).session(session).contentType(MediaType.APPLICATION_JSON)
        .content(objectMapper.writeValueAsString(body));
  }

  private MockHttpServletRequestBuilder retentionProposal(MockHttpSession session, CsrfHeader csrf, String path,
      Map<String, ?> body) {
    return retentionProposal(session, path, body).header(csrf.name(), csrf.token());
  }

  private void assertStoredRetentionProposal(MvcResult result, Long inquiryId, Long attachmentId, long managerId,
      String reason) throws Exception {
    status().isCreated().match(result);
    jsonPath("$.code").value(201).match(result);
    jsonPath("$.data.decision").value("PROPOSED").match(result);
    jsonPath("$.data.retentionId").isNumber().match(result);
    var data = objectMapper.readTree(result.getResponse().getContentAsByteArray()).path("data");
    var proposedAt = Instant.parse(data.path("proposedAt").asString());
    assertThat(jdbc.query("""
        SELECT inquiry_id, report_id, inquiry_attachment_id, proposed_by_operator_id, proposal_reason,
            proposed_at, decision, decided_by_operator_id, decision_reason, decided_at, purge_at
        FROM case_evidence_retention WHERE id = ?
        """, (row, index) -> tuple(row.getObject(1, Long.class), row.getObject(2, Long.class),
        row.getObject(3, Long.class), row.getLong(4), row.getString(5),
        row.getObject(6, OffsetDateTime.class).toInstant(), row.getString(7),
        row.getObject(8, Long.class), row.getString(9), row.getObject(10), row.getObject(11)),
        data.path("retentionId").asLong()))
        .containsExactly(tuple(inquiryId, null, attachmentId, managerId, reason, proposedAt, "PROPOSED",
            null, null, null, null));
  }

  private MockHttpServletRequestBuilder assignToSelf(MockHttpSession session, CsrfHeader csrf, long inquiryId) {
    return put(ASSIGNMENT_PATH, inquiryId).secure(true).session(session).header(csrf.name(), csrf.token());
  }

  private MockHttpServletRequestBuilder patchInquiry(MockHttpSession session, String path, long inquiryId,
      Map<String, ?> body) {
    return patch(path, inquiryId).secure(true).session(session).contentType(MediaType.APPLICATION_JSON)
        .content(objectMapper.writeValueAsString(body));
  }

  private MockHttpServletRequestBuilder reassign(MockHttpSession session, CsrfHeader csrf, long inquiryId,
      long assigneeOperatorId, String reason) {
    return patchInquiry(session, ASSIGNMENT_PATH, inquiryId, Map.of("assigneeOperatorId", assigneeOperatorId, "reason", reason))
        .header(csrf.name(), csrf.token());
  }

  private MockHttpServletRequestBuilder saveAnswerDraft(MockHttpSession session, CsrfHeader csrf, long inquiryId,
      String draft) {
    return patchInquiry(session, ANSWER_DRAFT_PATH, inquiryId, Map.of("answerDraft", draft))
        .header(csrf.name(), csrf.token());
  }

  private MockHttpServletRequestBuilder saveInternalMemo(MockHttpSession session, CsrfHeader csrf, long inquiryId,
      String memo) {
    return patchInquiry(session, INTERNAL_MEMO_PATH, inquiryId, Map.of("internalMemo", memo))
        .header(csrf.name(), csrf.token());
  }

  private MockHttpServletRequestBuilder confirmAnswer(MockHttpSession session, CsrfHeader csrf, long inquiryId) {
    return post(ANSWER_CONFIRMATION_PATH, inquiryId).secure(true).session(session).header(csrf.name(), csrf.token());
  }

  private Instant assertAssignmentResponse(MvcResult result, long inquiryId, long operatorId) throws Exception {
    status().isOk().match(result);
    jsonPath("$.data.inquiryId").value(inquiryId).match(result);
    jsonPath("$.data.status").value("IN_PROGRESS").match(result);
    jsonPath("$.data.assigneeOperatorId").value(operatorId).match(result);
    return Instant.parse(objectMapper.readTree(result.getResponse().getContentAsByteArray())
        .path("data").path("assignedAt").asString());
  }

  private StoredAssignment readAssignment(long inquiryId) {
    return jdbc.queryForObject("""
        SELECT status, assignee_operator_id, assigned_at FROM inquiry WHERE id = ?
        """, (row, index) -> {
      var assignedAt = row.getObject("assigned_at", OffsetDateTime.class);
      return new StoredAssignment(InquiryStatus.valueOf(row.getString("status")),
          row.getObject("assignee_operator_id", Long.class), assignedAt == null ? null : assignedAt.toInstant());
    }, inquiryId);
  }

  private List<StoredReassignmentAudit> readReassignmentAudits(long inquiryId) {
    return jdbc.query("""
        SELECT actor_operator_id, previous_assignee_operator_id, new_assignee_operator_id, reason, created_at
        FROM inquiry_reassignment_audit WHERE inquiry_id = ? ORDER BY id
        """, (row, index) -> new StoredReassignmentAudit(row.getLong("actor_operator_id"),
        row.getObject("previous_assignee_operator_id", Long.class), row.getLong("new_assignee_operator_id"),
        row.getString("reason"), row.getObject("created_at", OffsetDateTime.class).toInstant()), inquiryId);
  }

  private StoredInquiryText readInquiryText(long inquiryId) {
    return jdbc.queryForObject("""
        SELECT public_answer, internal_memo FROM inquiry WHERE id = ?
        """, (row, index) -> new StoredInquiryText(row.getString("public_answer"), row.getString("internal_memo")),
        inquiryId);
  }

  private StoredAnswerState readAnswerState(long inquiryId) {
    return jdbc.queryForObject("""
        SELECT status, public_answer, answered_at FROM inquiry WHERE id = ?
        """, (row, index) -> {
      var answeredAt = row.getObject("answered_at", OffsetDateTime.class);
      return new StoredAnswerState(InquiryStatus.valueOf(row.getString("status")), row.getString("public_answer"),
          answeredAt == null ? null : answeredAt.toInstant());
    }, inquiryId);
  }

  private long countRequestsWaitingForInquiryLock() {
    // 두 번째 요청이 첫 번째 요청 뒤에서 대기하는 경우도 잠금 대기 사슬에 포함한다.
    return jdbc.queryForObject("""
        WITH RECURSIVE waiting(pid) AS (
          SELECT pg_backend_pid()
          UNION
          SELECT locks.pid
          FROM pg_locks locks
          JOIN waiting ON waiting.pid = ANY (pg_blocking_pids(locks.pid))
          WHERE NOT locks.granted AND locks.pid IS NOT NULL
        )
        SELECT count(*) - 1 FROM waiting
        """, Long.class);
  }

  private void assertDownloadHeaders(MockHttpServletResponse response) {
    assertThat(response.getContentType()).isEqualTo(MediaType.IMAGE_PNG_VALUE);
    assertThat(response.getHeader(HttpHeaders.CONTENT_LENGTH)).isEqualTo(String.valueOf(DOWNLOAD_BYTES.length));
    assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");

    var disposition = ContentDisposition.parse(response.getHeader(HttpHeaders.CONTENT_DISPOSITION));
    assertThat(disposition.isAttachment()).isTrue();
    assertThat(disposition.getFilename()).isEqualTo(DOWNLOAD_FILENAME);
  }

  private void assertFilteredPage(MockHttpSession session, int page, long... ids) throws Exception {
    assertInquiryIds(list(session).param("title", "타이머").param("authorNickname", "페이지")
        .param("page", String.valueOf(page)).param("size", "2"), ids)
        .andExpect(jsonPath("$.data.page").value(page))
        .andExpect(jsonPath("$.data.size").value(2))
        .andExpect(jsonPath("$.data.totalElements").value(3))
        .andExpect(jsonPath("$.data.totalPages").value(2));
  }

  private ResultActions assertInquiryIds(MockHttpServletRequestBuilder request, long... ids) throws Exception {
    var result = mvc.perform(request)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.inquiries.length()").value(ids.length));
    for (int index = 0; index < ids.length; index++) {
      result.andExpect(jsonPath("$.data.inquiries[%d].inquiryId", index).value(ids[index]));
    }
    return result;
  }

  private MockHttpServletRequestBuilder list(MockHttpSession session) {
    return get(PATH).secure(true).session(session);
  }

  private MockHttpServletRequestBuilder detail(MockHttpSession session, long inquiryId) {
    return get(PATH + "/{inquiryId}", inquiryId).secure(true).session(session);
  }

  private void assertDailyFocus(MockHttpSession admin, long inquiryId, LocalDate focusDate, long totalMs,
      long savedMs, long pendingMs, String saveStatus) throws Exception {
    mvc.perform(detail(admin, inquiryId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.dailyFocus.focusDate").value(focusDate.toString()))
        .andExpect(jsonPath("$.data.dailyFocus.totalFocusMs").value(totalMs))
        .andExpect(jsonPath("$.data.dailyFocus.savedFocusMs").value(savedMs))
        .andExpect(jsonPath("$.data.dailyFocus.pendingFocusMs").value(pendingMs))
        .andExpect(jsonPath("$.data.dailyFocus.saveStatus").value(saveStatus));
  }

  private MockHttpSession login(String loginId) throws Exception {
    var session = new MockHttpSession();
    var csrf = readCsrf(session);
    var result = mvc.perform(post(ADMIN_AUTH_PATH + "/login").secure(true).session(session)
            .header(csrf.name(), csrf.token())
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("loginId", loginId, "password", OPERATOR_PASSWORD))))
        .andExpect(status().isNoContent()).andReturn();
    return (MockHttpSession) result.getRequest().getSession(false);
  }

  private CsrfHeader readCsrf(MockHttpSession session) throws Exception {
    var response = mvc.perform(get(ADMIN_AUTH_PATH + "/csrf").secure(true).session(session))
        .andExpect(status().isOk()).andReturn().getResponse();
    var data = objectMapper.readTree(response.getContentAsByteArray()).path("data");
    return new CsrfHeader(data.path("headerName").asString(), data.path("token").asString());
  }

  private long adminOperatorId() {
    return operatorAccounts.findByLoginId(ADMIN_LOGIN_ID).orElseThrow().getOperatorId();
  }

  private long registerManager(long guestId, String loginId) {
    var account = OperatorAccount.createManager(guestId);
    account.registerManagerCredentials(loginId, passwordEncoder.encode(OPERATOR_PASSWORD));
    return operatorAccounts.saveAndFlush(account).getOperatorId();
  }

  private GuestSession signUp(String nickname) {
    String token = guestService.guestSignUp(new GuestSignUpRequest(nickname, null, null));
    return new GuestSession(authService.validateHttpSession(token), new Cookie("guestId", token));
  }

  private long insertInquiry(long authorId, String title) {
    return insertInquiry(authorId, title, null, CREATED_AT);
  }

  private long insertInquiry(long authorId, String title, Long assigneeId, OffsetDateTime createdAt) {
    String inquiryStatus = assigneeId == null ? "RECEIVED" : "IN_PROGRESS";
    OffsetDateTime assignedAt = assigneeId == null ? null : createdAt.plusMinutes(1);

    return transaction().execute(ignored -> jdbc.queryForObject("""
        INSERT INTO inquiry (guest_id, assignee_operator_id, title, body, internal_memo, status, created_at, assigned_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        RETURNING id
        """, Long.class, authorId, assigneeId, title, INQUIRY_BODY, INTERNAL_MEMO, inquiryStatus, createdAt, assignedAt));
  }

  private void setAnswered(long inquiryId, String answer, OffsetDateTime answeredAt) {
    transaction().executeWithoutResult(ignored -> jdbc.update("""
        UPDATE inquiry SET status = 'ANSWERED', answered_at = ?, public_answer = ? WHERE id = ?
        """, answeredAt, answer, inquiryId));
  }

  private AttachmentFixture insertDownloadableAttachment(long inquiryId) {
    return insertAttachment(inquiryId, 1, DOWNLOAD_FILENAME, MediaType.IMAGE_PNG_VALUE, DOWNLOAD_BYTES.length);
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

  private void insertDailyFocus(DailyFocusId focusId, long totalMs) {
    transaction().executeWithoutResult(ignored -> jdbc.update("""
        INSERT INTO daily_focus (guest_id, focus_date, total_focus_ms) VALUES (?, ?, ?)
        """, focusId.getGuestId(), focusId.getFocusDate(), totalMs));
  }

  private void settleFocus(long guestId, Instant startedAt, long elapsedMs) {
    long durationMs = TIMER_DURATIONS.durationMs(Phase.FOCUS);
    var running = new TimerState(UUID.randomUUID(), Phase.FOCUS, Status.RUNNING, durationMs,
        startedAt, startedAt.plusMillis(durationMs), null, TIMER_DURATIONS, 0);
    timerStore.update(guestId, ignored -> running);
    focusSettlement.settle(guestId, startedAt.plusMillis(elapsedMs));
  }

  private TransactionTemplate transaction() {
    return new TransactionTemplate(transactionManager);
  }

  private static String jdbcUrl() {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  private record GuestSession(long id, Cookie cookie) {
  }

  private record AttachmentFixture(long id, String objectKey) {
  }

  private record CsrfHeader(String name, String token) {
  }

  private record StoredAssignment(InquiryStatus status, Long assigneeOperatorId, Instant assignedAt) {
  }

  private record StoredReassignmentAudit(long actorOperatorId, Long previousAssigneeOperatorId,
                                         long newAssigneeOperatorId, String reason, Instant changedAt) {
  }

  private record StoredInquiryText(String publicAnswer, String internalMemo) {
  }

  private record StoredAnswerState(InquiryStatus status, String publicAnswer, Instant answeredAt) {
  }

  private record StoredRetentionDecision(Decision decision, Long operatorId, String reason, Instant decidedAt,
                                         Instant purgeAt) {

    private StoredRetentionDecision withPurgeAt(Instant purgeAt) {
      return new StoredRetentionDecision(decision, operatorId, reason, decidedAt, purgeAt);
    }
  }
}
