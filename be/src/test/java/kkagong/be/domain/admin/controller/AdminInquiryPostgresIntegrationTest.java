package kkagong.be.domain.admin.controller;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.service.AuthService;
import kkagong.be.domain.guest.service.GuestService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(properties = {
    "spring.jpa.show-sql=false",
    "kkagong.guest.expiration-cleanup-cron=-",
    "kkagong.guest.access-ip-cleanup-cron=-"
})
@AutoConfigureMockMvc
@ActiveProfiles("postgresql")
class AdminInquiryPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final String SCHEMA = "admin_inquiry_test_" + UUID.randomUUID().toString().replace("-", "");
  private static final String PATH = "/api/v1/admin/inquiries";
  private static final String ADMIN_AUTH_PATH = "/api/v1/admin/auth";
  private static final String ADMIN_LOGIN_ID = "inquiry-initial-admin";
  private static final String OPERATOR_PASSWORD = "inquiry-test-password";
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

  @Autowired
  private PasswordEncoder passwordEncoder;

  @Autowired
  private OperatorAccountRepository operatorAccounts;

  @Autowired
  private ObjectMapper objectMapper;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", AdminInquiryPostgresIntegrationTest::jdbcUrl);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
    registry.add("kkagong.admin.bootstrap.login-id", () -> ADMIN_LOGIN_ID);
    registry.add("kkagong.admin.bootstrap.password", () -> OPERATOR_PASSWORD);
  }

  @BeforeEach
  void clearInquiries() {
    transaction().executeWithoutResult(ignored -> jdbc.update("DELETE FROM inquiry"));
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

  private MockHttpSession login(String loginId) throws Exception {
    var session = new MockHttpSession();
    var csrfResponse = mvc.perform(get(ADMIN_AUTH_PATH + "/csrf").secure(true).session(session))
        .andExpect(status().isOk()).andReturn().getResponse();
    var csrf = objectMapper.readTree(csrfResponse.getContentAsString()).path("data");
    var result = mvc.perform(post(ADMIN_AUTH_PATH + "/login").secure(true).session(session)
            .header(csrf.path("headerName").asString(), csrf.path("token").asString())
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("loginId", loginId, "password", OPERATOR_PASSWORD))))
        .andExpect(status().isNoContent()).andReturn();
    return (MockHttpSession) result.getRequest().getSession(false);
  }

  private long registerManager(long guestId, String loginId) {
    var account = OperatorAccount.createManager(guestId);
    account.registerManagerCredentials(loginId, passwordEncoder.encode(OPERATOR_PASSWORD));
    return operatorAccounts.saveAndFlush(account).getOperatorId();
  }

  private GuestSession signUp(String nickname) {
    String token = guestService.guestSignUp(new GuestSignUpRequest(nickname, null, null));
    return new GuestSession(authService.validateToken(token), new Cookie("guestId", token));
  }

  private long insertInquiry(long authorId, String title) {
    return insertInquiry(authorId, title, null, CREATED_AT);
  }

  private long insertInquiry(long authorId, String title, Long assigneeId, OffsetDateTime createdAt) {
    String inquiryStatus = assigneeId == null ? "RECEIVED" : "IN_PROGRESS";
    OffsetDateTime assignedAt = assigneeId == null ? null : createdAt.plusMinutes(1);

    return transaction().execute(ignored -> jdbc.queryForObject("""
        INSERT INTO inquiry (guest_id, assignee_operator_id, title, body, internal_memo, status, created_at, assigned_at)
        VALUES (?, ?, ?, '문의 본문', '내부 메모', ?, ?, ?)
        RETURNING id
        """, Long.class, authorId, assigneeId, title, inquiryStatus, createdAt, assignedAt));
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
