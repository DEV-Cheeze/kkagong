package kkagong.be.domain.admin.controller;

import static java.util.concurrent.TimeUnit.SECONDS;
import static kkagong.be.domain.notification.enums.GuestNotificationType.REPORT_RESOLVED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention.Decision;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.dto.request.ProfileUpdateRequest;
import kkagong.be.domain.guest.service.AuthService;
import kkagong.be.domain.guest.service.GuestDeletionService;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.domain.notification.GuestNotificationTestSupport;
import kkagong.be.domain.report.enums.ReportResultType;
import kkagong.be.domain.report.enums.ReportStatus;
import kkagong.be.domain.report.enums.ReportType;
import kkagong.be.domain.todo.dto.request.TodoCreateRequest;
import kkagong.be.domain.todo.service.TodoCommandService;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.room.RoomParticipant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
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
@Import(GuestNotificationTestSupport.class)
@ExtendWith(OutputCaptureExtension.class)
class AdminReportPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final String SCHEMA = "admin_report_test_" + UUID.randomUUID().toString().replace("-", "");
  private static final String PATH = "/api/v1/admin/reports";
  private static final String DETAIL_PATH = PATH + "/{reportId}";
  private static final String ASSIGNMENT_PATH = DETAIL_PATH + "/assignee";
  private static final String REVIEW_PATH = DETAIL_PATH + "/review";
  private static final String RESOLUTION_PATH = DETAIL_PATH + "/resolve";
  private static final String RETENTION_PROPOSAL_PATH = DETAIL_PATH + "/retention-proposals";
  private static final String RETENTION_DECISION_PATH = "/api/v1/admin/retention-proposals/{retentionId}/decision";
  private static final String SANCTIONS_PATH = "/api/v1/admin/guests/{guestId}/sanctions";
  private static final String ADMIN_AUTH_PATH = "/api/v1/admin/auth";
  private static final String ADMIN_LOGIN_ID = "report-initial-admin";
  private static final String OPERATOR_PASSWORD = "report-test-password";
  private static final OffsetDateTime CREATED_AT = OffsetDateTime.parse("2026-12-15T08:30:00+09:00");
  private static final String INCIDENT_NICKNAME = "당시 닉네임";
  private static final String INCIDENT_TASK_TITLE = "신고 당시 공개 작업";
  private static final String REPORT_DESCRIPTION = "공개 작업명에 부적절한 표현이 있었습니다.";
  private static final String INTERNAL_REVIEW = "신고에 기록된 작업명을 검토했습니다.";
  private static final String PUBLIC_RESULT = "신고하신 내용을 확인했습니다.";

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
  private PasswordEncoder passwordEncoder;

  @Autowired
  private OperatorAccountRepository operatorAccounts;

  @Autowired
  private ObjectMapper objectMapper;

  @Autowired
  private RoomManager roomManager;

  @Autowired
  private TodoCommandService todoCommandService;

  @MockitoSpyBean(name = "clock")
  private Clock clock;

  private long reporterId;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", AdminReportPostgresIntegrationTest::jdbcUrl);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
    registry.add("kkagong.admin.bootstrap.login-id", () -> ADMIN_LOGIN_ID);
    registry.add("kkagong.admin.bootstrap.password", () -> OPERATOR_PASSWORD);
  }

  @BeforeEach
  void setUp() {
    transaction().executeWithoutResult(ignored -> {
      jdbc.update("DELETE FROM guest_sanction_audit");
      jdbc.update("DELETE FROM guest_sanction");
      jdbc.update("DELETE FROM report");
    });
    reporterId = signUp("신고자");
  }

  @AfterAll
  static void dropTestSchema() {
    var cleanup = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  @DisplayName("신고 목록 GET과 HEAD는 관리자·매니저에게 열리고 미인증 요청은 401이다")
  void permitsBothOperatorRolesAndRequiresSessionForGetAndHead() throws Exception {
    long targetId = signUp("신고 대상");
    long reportId = insertReport(targetId, "당시 닉네임", ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT);
    String managerLogin = "report-list-manager";
    registerManager(managerLogin);

    var admin = login(ADMIN_LOGIN_ID);
    var manager = login(managerLogin);

    assertReportIds(list(admin), reportId)
        .andExpect(jsonPath("$.data.page").value(0))
        .andExpect(jsonPath("$.data.size").value(20))
        .andExpect(jsonPath("$.data.totalElements").value(1));
    assertReportIds(list(manager), reportId);
    mvc.perform(get(PATH).secure(true)).andExpect(status().isUnauthorized());

    mvc.perform(head(PATH).secure(true).session(admin)).andExpect(status().isOk());
    mvc.perform(head(PATH).secure(true).session(manager)).andExpect(status().isOk());
    mvc.perform(head(PATH).secure(true)).andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("신고 번호·대상 ID·신고 당시 닉네임·유형·상태를 개별 검색한다")
  void filtersEachReportFieldIndependently() throws Exception {
    // 현재 닉네임과 신고 당시 닉네임을 다르게 두고 각 검색 조건의 결과도 서로 다르게 준비한다.
    long firstTarget = signUp("현재 첫 대상");
    long secondTarget = signUp("현재 둘째 대상");
    long first = insertReport(firstTarget, "Cedar 첫 이름", ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT);
    long second = insertReport(secondTarget, "Cedar 둘째 이름",
        ReportType.OFFENSIVE_BEHAVIOR, ReportStatus.UNDER_REVIEW, CREATED_AT);
    long third = insertReport(firstTarget, "다른 당시 이름",
        ReportType.INAPPROPRIATE_TASK_TITLE, ReportStatus.UNDER_REVIEW, CREATED_AT);
    long fourth = insertReport(secondTarget, "이전 이름", ReportType.BUG_ABUSE, ReportStatus.RESOLVED, CREATED_AT);
    var admin = login(ADMIN_LOGIN_ID);

    assertReportIds(list(admin).param("reportId", Long.toString(second)), second)
        .andExpect(jsonPath("$.data.reports[0].target.guestId").value(secondTarget))
        .andExpect(jsonPath("$.data.reports[0].target.nickname").value("Cedar 둘째 이름"))
        .andExpect(jsonPath("$.data.reports[0].type").value("OFFENSIVE_BEHAVIOR"))
        .andExpect(jsonPath("$.data.reports[0].status").value("UNDER_REVIEW"));
    assertReportIds(list(admin).param("targetGuestId", Long.toString(firstTarget)), third, first);
    assertReportIds(list(admin).param("targetNickname", " cEdAr "), second, first);
    assertReportIds(list(admin).param("targetNickname", "현재 첫 대상"));
    assertReportIds(list(admin).param("type", "BUG_ABUSE"), fourth, first);
    assertReportIds(list(admin).param("status", "UNDER_REVIEW"), third, second);
  }

  @Test
  @DisplayName("검색 조건을 함께 보내면 모든 조건을 적용하고 번호가 어긋나면 빈 목록을 반환한다")
  void appliesAllProvidedFiltersTogether() throws Exception {
    long target = signUp("조합 검색 대상");
    long otherTarget = signUp("조합 검색 타인");
    long match = insertReport(target, "조합 당시 닉네임",
        ReportType.BUG_ABUSE, ReportStatus.UNDER_REVIEW, CREATED_AT);
    insertReport(otherTarget, "조합 당시 닉네임", ReportType.BUG_ABUSE, ReportStatus.UNDER_REVIEW, CREATED_AT);
    insertReport(target, "다른 당시 닉네임", ReportType.BUG_ABUSE, ReportStatus.UNDER_REVIEW, CREATED_AT);
    insertReport(target, "조합 당시 닉네임", ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT);
    long wrongType = insertReport(target, "조합 당시 닉네임",
        ReportType.OFFENSIVE_BEHAVIOR, ReportStatus.UNDER_REVIEW, CREATED_AT);
    var admin = login(ADMIN_LOGIN_ID);
    var combined = list(admin)
        .param("targetGuestId", Long.toString(target))
        .param("targetNickname", "조합 당시")
        .param("type", "BUG_ABUSE")
        .param("status", "UNDER_REVIEW");

    assertReportIds(combined, match).andExpect(jsonPath("$.data.totalElements").value(1));
    assertReportIds(combined.param("reportId", Long.toString(wrongType)))
        .andExpect(jsonPath("$.data.totalElements").value(0));
  }

  @Test
  @DisplayName("검색 결과는 신고 ID 내림차순이고 마지막 페이지와 범위 밖에서도 전체 건수가 맞는다")
  void paginatesFilteredReportsByDescendingId() throws Exception {
    long target = signUp("페이지 검증 대상");
    // 접수 시각을 ID에 역순으로 넣어 어떤 값으로 정렬했는지 확인한다.
    long first = insertReport(target, "당시 대상", ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT.plusHours(2));
    long second = insertReport(target, "당시 대상", ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT.plusHours(1));
    long third = insertReport(target, "당시 대상", ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT);
    insertReport(target, "당시 대상", ReportType.OFFENSIVE_BEHAVIOR, ReportStatus.RECEIVED, CREATED_AT);
    var admin = login(ADMIN_LOGIN_ID);

    assertReportIds(list(admin).param("type", "BUG_ABUSE").param("size", "2").param("page", "0"), third, second)
        .andExpect(jsonPath("$.data.page").value(0))
        .andExpect(jsonPath("$.data.size").value(2))
        .andExpect(jsonPath("$.data.totalElements").value(3))
        .andExpect(jsonPath("$.data.totalPages").value(2));
    assertReportIds(list(admin).param("type", "BUG_ABUSE").param("size", "2").param("page", "1"), first)
        .andExpect(jsonPath("$.data.page").value(1))
        .andExpect(jsonPath("$.data.totalElements").value(3))
        .andExpect(jsonPath("$.data.totalPages").value(2));
    assertReportIds(list(admin).param("type", "BUG_ABUSE").param("size", "2").param("page", "2"))
        .andExpect(jsonPath("$.data.page").value(2))
        .andExpect(jsonPath("$.data.totalElements").value(3))
        .andExpect(jsonPath("$.data.totalPages").value(2));
  }

  @Test
  @DisplayName("신고 상세는 관리자와 담당 매니저에게 허용하고 비담당은 403, 미존재는 404를 반환한다")
  void restrictsReportDetailToAdminAndAssignedManager() throws Exception {
    String assignedLogin = "report-detail-assignee";
    String otherLogin = "report-detail-other";
    long assigneeId = registerManager(assignedLogin);
    registerManager(otherLogin);
    long targetId = signUp("상세 조회 대상");
    long assigned = insertReport(targetId, INCIDENT_NICKNAME, ReportType.BUG_ABUSE, ReportStatus.UNDER_REVIEW, CREATED_AT);
    long unassigned = insertReport(targetId, INCIDENT_NICKNAME, ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT);
    // 담당자가 다른 신고와 미배정 신고는 같은 매니저 세션으로도 상세에 접근할 수 없다.
    transaction().executeWithoutResult(ignored ->
        jdbc.update("UPDATE report SET assignee_operator_id = ? WHERE id = ?", assigneeId, assigned));
    var admin = login(ADMIN_LOGIN_ID);
    var assignee = login(assignedLogin);
    var other = login(otherLogin);

    mvc.perform(detail(admin, assigned))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.reportId").value(assigned));
    mvc.perform(detail(assignee, assigned))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.assigneeOperatorId").value(assigneeId));
    mvc.perform(detail(other, assigned))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(403));
    mvc.perform(detail(assignee, unassigned)).andExpect(status().isForbidden());
    mvc.perform(detail(admin, Long.MAX_VALUE)).andExpect(status().isNotFound());
    mvc.perform(detail(assignee, Long.MAX_VALUE))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value(404));
  }

  @Test
  @DisplayName("닉네임 변경·퇴장 시 신고 당시 정보를 유지하고 계정 삭제 뒤에는 미승인 원문을 숨긴다")
  void keepsReportSnapshotUntilUnapprovedEvidenceIsHiddenOnDeletion() throws Exception {
    long targetId = signUp(INCIDENT_NICKNAME);
    String currentNickname = "변경된 대상";
    String currentTaskTitle = "현재 공개 작업";
    long roomId = roomManager.generateRoom().getRoomId();
    roomManager.addParticipation(new RoomParticipant(UUID.randomUUID(), targetId, roomId, 0, CREATED_AT.toInstant()));
    try {
      long reportId = insertReport(targetId, INCIDENT_NICKNAME,
          ReportType.INAPPROPRIATE_TASK_TITLE, ReportStatus.RESOLVED, CREATED_AT);
      // 처리 완료된 신고에는 사건 당시의 방과 공개 작업명, 내부 판단과 공개 결과가 저장된다.
      transaction().executeWithoutResult(ignored -> jdbc.update("""
          UPDATE report SET room_id = ?, public_task_title = ?, description = ?, internal_review = ?, public_result = ?
          WHERE id = ?
          """, roomId, INCIDENT_TASK_TITLE, REPORT_DESCRIPTION, INTERNAL_REVIEW, PUBLIC_RESULT, reportId));

      var task = todoCommandService.createTodo(targetId,
          new TodoCreateRequest(UUID.randomUUID(), currentTaskTitle, null, null, null));
      todoCommandService.selectCurrentTodo(targetId, task.todoId());
      guestService.updateGuestProfile(targetId, new ProfileUpdateRequest(currentNickname, null, null));
      var admin = login(ADMIN_LOGIN_ID);

      assertResolvedReportDetail(admin, reportId, roomId)
          .andExpect(jsonPath("$.data.currentTarget.guestId").value(targetId))
          .andExpect(jsonPath("$.data.currentTarget.nickname").value(currentNickname))
          .andExpect(jsonPath("$.data.currentTarget.roomId").value(roomId))
          .andExpect(jsonPath("$.data.currentTarget.publicTaskTitle").value(currentTaskTitle));

      assertThat(roomManager.removeParticipation(targetId)).isPresent();
      assertResolvedReportDetail(admin, reportId, roomId)
          .andExpect(jsonPath("$.data.currentTarget.nickname").value(currentNickname))
          .andExpect(jsonPath("$.data.currentTarget.roomId").value(nullValue()))
          .andExpect(jsonPath("$.data.currentTarget.publicTaskTitle").value(nullValue()));

      assertThat(guestDeletionService.deleteGuest(targetId)).isTrue();
      assertHiddenResolvedReportDetail(admin, reportId);
    } finally {
      roomManager.removeParticipation(targetId);
    }
  }

  @ParameterizedTest
  @EnumSource(OperatorRole.class)
  @DisplayName("관리자와 매니저가 접수 신고를 본인에게 배정하고 재요청하면 최초 배정 시각을 유지한다")
  void assignsReceivedReportToSelfAndPreservesAssignedAtOnRetry(OperatorRole role) throws Exception {
    long reportId = insertReport(signUp("신고 대상"), INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT);
    String loginId = role == OperatorRole.ADMIN ? ADMIN_LOGIN_ID : "report-self-assign-manager";
    long operatorId = role == OperatorRole.ADMIN ? adminOperatorId() : registerManager(loginId);
    var session = login(loginId);
    var csrf = readCsrf(session);

    var first = mvc.perform(assignToSelf(session, csrf, reportId)).andReturn();
    Instant assignedAt = assertAssignmentResponse(first, reportId, operatorId);
    var expected = new StoredAssignment(ReportStatus.UNDER_REVIEW, operatorId, assignedAt);
    assertThat(readAssignment(reportId)).isEqualTo(expected);

    var retry = mvc.perform(assignToSelf(session, csrf, reportId)).andReturn();
    assertThat(assertAssignmentResponse(retry, reportId, operatorId)).isEqualTo(assignedAt);
    assertThat(readAssignment(reportId)).isEqualTo(expected);
  }

  @Test
  @DisplayName("두 운영자가 같은 신고를 동시에 배정하면 한 명만 성공하고 DB에 성공한 담당자만 남는다")
  void persistsOnlyTheWinnerOfConcurrentSelfAssignments() throws Exception {
    long reportId = insertReport(signUp("동시 배정 대상"), INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT);
    long adminId = adminOperatorId();
    String managerLogin = "report-concurrent-assign-manager";
    long managerId = registerManager(managerLogin);
    var admin = login(ADMIN_LOGIN_ID);
    var manager = login(managerLogin);
    var adminRequest = assignToSelf(admin, readCsrf(admin), reportId);
    var managerRequest = assignToSelf(manager, readCsrf(manager), reportId);

    var results = performConcurrentReportRequests(reportId, adminRequest, managerRequest);
    var adminResult = results.getFirst();
    var managerResult = results.getLast();
    int adminStatus = adminResult.getResponse().getStatus();
    int managerStatus = managerResult.getResponse().getStatus();
    assertThat(new int[]{adminStatus, managerStatus}).containsExactlyInAnyOrder(200, 409);

    boolean adminWon = adminStatus == HttpStatus.OK.value();
    long winnerId = adminWon ? adminId : managerId;
    Instant assignedAt = assertAssignmentResponse(adminWon ? adminResult : managerResult, reportId, winnerId);
    jsonPath("$.message").value(ErrorCode.REPORT_ASSIGNMENT_CONFLICT.getMessage())
        .match(adminWon ? managerResult : adminResult);
    assertThat(readAssignment(reportId))
        .isEqualTo(new StoredAssignment(ReportStatus.UNDER_REVIEW, winnerId, assignedAt));
  }

  @Test
  @DisplayName("CSRF 토큰이 없거나 다른 세션의 토큰이면 403을 반환하고 신고를 변경하지 않는다")
  void rejectsSelfAssignmentWithoutMatchingCsrf() throws Exception {
    long reportId = insertReport(signUp("CSRF 검증 대상"), INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT);
    var admin = login(ADMIN_LOGIN_ID);
    readCsrf(admin);
    var otherSessionCsrf = readCsrf(new MockHttpSession());

    mvc.perform(put(ASSIGNMENT_PATH, reportId).secure(true).session(admin))
        .andExpect(status().isForbidden());
    mvc.perform(assignToSelf(admin, otherSessionCsrf, reportId))
        .andExpect(status().isForbidden());
    assertThat(readAssignment(reportId)).isEqualTo(new StoredAssignment(ReportStatus.RECEIVED, null, null));
  }

  @Test
  @DisplayName("없는 신고를 본인에게 배정하면 404를 반환한다")
  void rejectsSelfAssignmentForMissingReport() throws Exception {
    var admin = login(ADMIN_LOGIN_ID);

    mvc.perform(assignToSelf(admin, readCsrf(admin), Long.MAX_VALUE))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value(ErrorCode.REPORT_NOT_FOUND.getMessage()));
  }

  @ParameterizedTest
  @EnumSource(OperatorRole.class)
  @DisplayName("담당 관리자와 매니저는 요청한 검토 필드만 수정하거나 null로 비울 수 있다")
  void updatesOnlyProvidedReviewFieldsAsAssignee(OperatorRole role) throws Exception {
    long reportId = insertReport(signUp("검토 대상"), INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT);
    String loginId = role == OperatorRole.ADMIN ? ADMIN_LOGIN_ID : "report-review-assignee";
    if (role == OperatorRole.MANAGER) {
      registerManager(loginId);
    }
    var session = login(loginId);
    var csrf = readCsrf(session);
    mvc.perform(assignToSelf(session, csrf, reportId)).andExpect(status().isOk());
    seedReviewText(reportId);

    // 두 필드 모두 기존 값이 있는 상태에서 한 필드씩 수정하고 DB의 상태와 생략한 필드를 확인한다.
    mvc.perform(patchReview(session, csrf, reportId, """
        {"internalReview": "수정된 내부 판단"}
        """)).andExpect(status().isOk()).andExpect(jsonPath("$.data").value(nullValue()));
    assertThat(readReview(reportId))
        .isEqualTo(new StoredReview(ReportStatus.UNDER_REVIEW, "수정된 내부 판단", PUBLIC_RESULT));

    mvc.perform(patchReview(session, csrf, reportId, """
        {"publicResult": null}
        """)).andExpect(status().isOk());
    assertThat(readReview(reportId))
        .isEqualTo(new StoredReview(ReportStatus.UNDER_REVIEW, "수정된 내부 판단", null));

    mvc.perform(patchReview(session, csrf, reportId, """
        {"publicResult": "수정된 결과 문구"}
        """)).andExpect(status().isOk());
    assertThat(readReview(reportId))
        .isEqualTo(new StoredReview(ReportStatus.UNDER_REVIEW, "수정된 내부 판단", "수정된 결과 문구"));

    mvc.perform(patchReview(session, csrf, reportId, """
        {"internalReview": null}
        """)).andExpect(status().isOk());
    assertThat(readReview(reportId))
        .isEqualTo(new StoredReview(ReportStatus.UNDER_REVIEW, null, "수정된 결과 문구"));
  }

  @Test
  @DisplayName("현재 담당자가 아닌 관리자와 매니저의 검토 수정은 403이고 저장된 내용이 유지된다")
  void rejectsReviewUpdateFromNonAssignees() throws Exception {
    long reportId = insertReport(signUp("검토 대상"), INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT);
    String ownerLogin = "report-review-owner";
    String otherLogin = "report-review-other";
    registerManager(ownerLogin);
    registerManager(otherLogin);
    var owner = login(ownerLogin);
    mvc.perform(assignToSelf(owner, readCsrf(owner), reportId)).andExpect(status().isOk());
    seedReviewText(reportId);

    var admin = login(ADMIN_LOGIN_ID);
    var otherManager = login(otherLogin);
    String body = """
        {"internalReview": "비담당 수정"}
        """;
    mvc.perform(patchReview(admin, readCsrf(admin), reportId, body)).andExpect(status().isForbidden());
    mvc.perform(patchReview(otherManager, readCsrf(otherManager), reportId, body)).andExpect(status().isForbidden());
    assertThat(readReview(reportId)).isEqualTo(new StoredReview(ReportStatus.UNDER_REVIEW, INTERNAL_REVIEW, PUBLIC_RESULT));
  }

  @Test
  @DisplayName("검토 수정의 CSRF 누락과 다른 세션 토큰은 403이고 저장된 내용이 유지된다")
  void rejectsReviewUpdateWithoutMatchingCsrf() throws Exception {
    long reportId = insertReport(signUp("검토 대상"), INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, ReportStatus.UNDER_REVIEW, CREATED_AT);
    seedReviewText(reportId);
    var admin = login(ADMIN_LOGIN_ID);
    readCsrf(admin);
    var otherSessionCsrf = readCsrf(new MockHttpSession());
    String body = """
        {"publicResult": null}
        """;

    mvc.perform(patchReview(admin, reportId, body)).andExpect(status().isForbidden());
    mvc.perform(patchReview(admin, otherSessionCsrf, reportId, body)).andExpect(status().isForbidden());
    assertThat(readReview(reportId)).isEqualTo(new StoredReview(ReportStatus.UNDER_REVIEW, INTERNAL_REVIEW, PUBLIC_RESULT));
  }

  @Test
  @DisplayName("담당자가 처리 완료된 신고를 수정하면 409이고 확정된 내용이 유지된다")
  void rejectsReviewUpdateForResolvedReport() throws Exception {
    long reportId = insertReport(signUp("검토 대상"), INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, ReportStatus.RESOLVED, CREATED_AT);
    seedReviewText(reportId);
    var admin = login(ADMIN_LOGIN_ID);

    mvc.perform(patchReview(admin, readCsrf(admin), reportId, """
        {"internalReview": null, "publicResult": "완료 후 수정"}
        """))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.REPORT_REVIEW_CONFLICT.getMessage()));
    assertThat(readReview(reportId)).isEqualTo(new StoredReview(ReportStatus.RESOLVED, INTERNAL_REVIEW, PUBLIC_RESULT));
  }

  @Test
  @DisplayName("없는 신고의 검토 수정을 요청하면 404를 반환한다")
  void rejectsReviewUpdateForMissingReport() throws Exception {
    var admin = login(ADMIN_LOGIN_ID);

    mvc.perform(patchReview(admin, readCsrf(admin), Long.MAX_VALUE, """
        {"internalReview": "검토 내용"}
        """))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value(ErrorCode.REPORT_NOT_FOUND.getMessage()));
  }

  @ParameterizedTest
  @EnumSource(OperatorRole.class)
  @DisplayName("담당 운영자가 조치 없음으로 확정하면 결과와 완료 시각을 저장하고 재요청에도 유지한다")
  void resolvesWithoutActionAndKeepsTheSameResultOnRetry(OperatorRole role) throws Exception {
    long reportId = insertReport(signUp("처리 대상"), INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT);
    String loginId = role == OperatorRole.ADMIN ? ADMIN_LOGIN_ID : "report-resolve-assignee";
    if (role == OperatorRole.MANAGER) {
      registerManager(loginId);
    }
    var session = login(loginId);
    var csrf = readCsrf(session);
    mvc.perform(assignToSelf(session, csrf, reportId)).andExpect(status().isOk());
    seedReviewText(reportId);

    var first = mvc.perform(resolveReport(session, csrf, reportId, ReportResultType.NO_ACTION)).andReturn();
    Instant resolvedAt = assertResolutionResponse(first, reportId, ReportResultType.NO_ACTION);
    var expected = new StoredResolution(ReportStatus.RESOLVED, ReportResultType.NO_ACTION, resolvedAt);
    assertThat(readResolution(reportId)).isEqualTo(expected);

    var retry = mvc.perform(resolveReport(session, csrf, reportId, ReportResultType.NO_ACTION)).andReturn();
    assertThat(assertResolutionResponse(retry, reportId, ReportResultType.NO_ACTION)).isEqualTo(resolvedAt);
    assertThat(readResolution(reportId)).isEqualTo(expected);
    assertThat(readReview(reportId)).isEqualTo(new StoredReview(ReportStatus.RESOLVED, INTERNAL_REVIEW, PUBLIC_RESULT));
    notifications.assertOnlyRecipient(REPORT_RESOLVED, reportId, reporterId);
  }

  @ParameterizedTest
  @EnumSource(OperatorRole.class)
  @DisplayName("대상 삭제 후 신고 원문을 파기해도 최초 조치 적용 결과와 완료 시각을 유지한다")
  void resolvesWithLinkedSanctionAndKeepsTheSameResultOnRetry(OperatorRole role) throws Exception {
    long targetId = signUp("조치 적용 대상");
    long reportId = insertReport(targetId, INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT);
    transaction().executeWithoutResult(ignored -> jdbc.update("UPDATE report SET description = ? WHERE id = ?",
        REPORT_DESCRIPTION, reportId));
    String loginId = role == OperatorRole.ADMIN ? ADMIN_LOGIN_ID : "report-action-assignee";
    if (role == OperatorRole.MANAGER) {
      registerManager(loginId);
    }
    var session = login(loginId);
    var csrf = readCsrf(session);
    mvc.perform(assignToSelf(session, csrf, reportId)).andExpect(status().isOk());
    seedReviewText(reportId);
    long sanctionId = applyLinkedWarning(session, csrf, reportId, targetId);

    var first = mvc.perform(resolveReport(session, csrf, reportId, ReportResultType.ACTION_APPLIED)).andReturn();
    Instant resolvedAt = assertResolutionResponse(first, reportId, ReportResultType.ACTION_APPLIED);
    var expected = new StoredResolution(ReportStatus.RESOLVED, ReportResultType.ACTION_APPLIED, resolvedAt);
    assertThat(readResolution(reportId)).isEqualTo(expected);
    assertThat(readReview(reportId)).isEqualTo(new StoredReview(ReportStatus.RESOLVED, INTERNAL_REVIEW, PUBLIC_RESULT));

    // 대상 계정을 삭제한 뒤 원문 파기 트랜잭션이 커밋되기를 기다린다.
    assertThat(guestDeletionService.deleteGuest(targetId)).isTrue();
    assertThat(jdbc.queryForObject("SELECT guest_id FROM guest_sanction WHERE id = ?", Long.class, sanctionId))
        .isNull();
    await("삭제된 대상의 신고 원문 파기").atMost(8, SECONDS).untilAsserted(() ->
        assertThat(jdbc.queryForMap("""
            SELECT original_purged_at, description, internal_review, public_result FROM report WHERE id = ?
            """, reportId)).hasEntrySatisfying("original_purged_at", purgedAt -> assertThat(purgedAt).isNotNull())
            .containsEntry("description", null)
            .containsEntry("internal_review", null)
            .containsEntry("public_result", null));

    // 원문 파기가 끝난 뒤에도 같은 확정 요청은 최초 결과와 완료 시각을 반환한다.
    mvc.perform(resolveReport(session, csrf, reportId, ReportResultType.ACTION_APPLIED))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.reportId").value(reportId))
        .andExpect(jsonPath("$.data.status").value(ReportStatus.RESOLVED.name()))
        .andExpect(jsonPath("$.data.resultType").value(ReportResultType.ACTION_APPLIED.name()))
        .andExpect(jsonPath("$.data.resolvedAt").value(resolvedAt.toString()))
        .andExpect(jsonPath("$.data.publicResult").value(nullValue()));
    mvc.perform(resolveReport(session, csrf, reportId, ReportResultType.NO_ACTION))
        .andExpect(status().isConflict());
    assertThat(readResolution(reportId)).isEqualTo(expected);
    assertThat(jdbc.queryForList("SELECT id FROM guest_sanction WHERE report_id = ?", Long.class, reportId))
        .containsExactly(sanctionId);
  }

  @ParameterizedTest
  @EnumSource(ReportResultType.class)
  @DisplayName("같은 담당자의 동시 확정 요청 두 건은 최초 결과와 완료 시각을 반환한다")
  void keepsOneResolutionForConcurrentRequests(ReportResultType resultType) throws Exception {
    long targetId = signUp("동시 확정 대상");
    long reportId = insertReport(targetId, INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, ReportStatus.UNDER_REVIEW, CREATED_AT);
    seedReviewText(reportId);
    var session = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(session);
    if (resultType == ReportResultType.ACTION_APPLIED) {
      applyLinkedWarning(session, csrf, reportId, targetId);
    }

    var responses = performConcurrentReportRequests(reportId,
        resolveReport(session, csrf, reportId, resultType),
        resolveReport(session, csrf, reportId, resultType));

    Instant resolvedAt = assertResolutionResponse(responses.getFirst(), reportId, resultType);
    assertThat(assertResolutionResponse(responses.getLast(), reportId, resultType)).isEqualTo(resolvedAt);
    assertThat(readResolution(reportId))
        .isEqualTo(new StoredResolution(ReportStatus.RESOLVED, resultType, resolvedAt));
    notifications.assertOnlyRecipient(REPORT_RESOLVED, reportId, reporterId);
  }

  @Test
  @DisplayName("신고 결과 확정이 커밋에서 실패하면 검토 상태가 유지되고 결과 알림은 저장되지 않는다")
  void doesNotNotifyWhenReportResolutionRollsBack() throws Exception {
    long reportId = insertReport(signUp("확정 롤백 대상"), INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, ReportStatus.UNDER_REVIEW, CREATED_AT);
    seedReviewText(reportId);
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);

    notifications.rejectSourceCommit("report");
    try {
      var failed = mvc.perform(resolveReport(admin, csrf, reportId, ReportResultType.NO_ACTION))
          .andExpect(status().isInternalServerError()).andReturn();

      assertThat(failed.getResolvedException()).hasStackTraceContaining("reject_test_notification_source_commit");
      assertThat(readResolution(reportId)).isEqualTo(new StoredResolution(ReportStatus.UNDER_REVIEW, null, null));
      notifications.assertNoNotification(REPORT_RESOLVED, reporterId);
    } finally {
      notifications.restoreSourceCommit("report");
    }
  }

  @Test
  @DisplayName("결과 알림의 PostgreSQL 저장이 실패해도 신고 결과 확정은 200으로 성공한다")
  void resolvesReportWhenNotificationInsertFails(CapturedOutput output) throws Exception {
    long reportId = insertReport(signUp("결과 알림 실패 대상"), INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, ReportStatus.UNDER_REVIEW, CREATED_AT);
    seedReviewText(reportId);
    var admin = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(admin);

    notifications.rejectNotificationInsert(REPORT_RESOLVED, reporterId);
    try {
      var response = mvc.perform(resolveReport(admin, csrf, reportId, ReportResultType.NO_ACTION)).andReturn();
      Instant resolvedAt = assertResolutionResponse(response, reportId, ReportResultType.NO_ACTION);

      assertThat(readResolution(reportId))
          .isEqualTo(new StoredResolution(ReportStatus.RESOLVED, ReportResultType.NO_ACTION, resolvedAt));
      notifications.assertNoNotification(REPORT_RESOLVED, reporterId);
      assertThat(output).contains("게스트 알림 저장 실패. guestId=" + reporterId + ", type=REPORT_RESOLVED, sourceId=" + reportId)
          .contains("reject_test_notification_insert");
    } finally {
      notifications.restoreNotificationInsert();
    }
  }

  @ParameterizedTest
  @EnumSource(value = ReportStatus.class, names = {"UNDER_REVIEW", "RESOLVED"})
  @DisplayName("연결된 조치 없이 조치 적용을 요청하면 409이고 저장된 상태와 확정 정보가 유지된다")
  void rejectsActionAppliedWithoutLinkedAction(ReportStatus reportStatus) throws Exception {
    long reportId = insertReport(signUp("조치 검증 대상"), INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, reportStatus, CREATED_AT);
    var before = readResolution(reportId);
    var admin = login(ADMIN_LOGIN_ID);

    mvc.perform(resolveReport(admin, readCsrf(admin), reportId, ReportResultType.ACTION_APPLIED))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.REPORT_RESOLUTION_ACTION_REQUIRED.getMessage()));
    assertThat(readResolution(reportId)).isEqualTo(before);
  }

  @Test
  @DisplayName("제재의 신고 번호나 대상 게스트가 다르면 조치 적용을 409로 거부한다")
  void rejectsActionAppliedWhenSanctionReportOrTargetDiffers() throws Exception {
    long targetId = signUp("조치 확인 대상");
    long reportId = insertReport(targetId, INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, ReportStatus.UNDER_REVIEW, CREATED_AT);
    long otherReportId = insertReport(targetId, INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, ReportStatus.UNDER_REVIEW, CREATED_AT);
    var session = login(ADMIN_LOGIN_ID);
    var csrf = readCsrf(session);
    long sanctionId = applyLinkedWarning(session, csrf, otherReportId, targetId);
    var before = readResolution(reportId);

    mvc.perform(resolveReport(session, csrf, reportId, ReportResultType.ACTION_APPLIED))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.REPORT_RESOLUTION_ACTION_REQUIRED.getMessage()));
    assertThat(readResolution(reportId)).isEqualTo(before);

    // 정상 제재 API가 막는 대상 불일치 자료를 DB에 만들어 확정 경로에서도 거부되는지 확인한다.
    long otherTargetId = signUp("다른 조치 대상");
    assertThat(jdbc.update("UPDATE guest_sanction SET report_id = ?, guest_id = ? WHERE id = ?",
        reportId, otherTargetId, sanctionId)).isOne();
    mvc.perform(resolveReport(session, csrf, reportId, ReportResultType.ACTION_APPLIED))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.REPORT_RESOLUTION_ACTION_REQUIRED.getMessage()));
    assertThat(readResolution(reportId)).isEqualTo(before);
  }

  @ParameterizedTest
  @EnumSource(ReportResultType.class)
  @DisplayName("비담당 관리자와 매니저의 확정 요청은 403이고 검토 중 상태를 유지한다")
  void rejectsResolutionFromNonAssignees(ReportResultType resultType) throws Exception {
    long targetId = signUp("처리 대상");
    long reportId = insertReport(targetId, INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT);
    String ownerLogin = "report-resolve-owner-" + resultType.name();
    String otherLogin = "report-resolve-other-" + resultType.name();
    registerManager(ownerLogin);
    registerManager(otherLogin);
    var owner = login(ownerLogin);
    var ownerCsrf = readCsrf(owner);
    mvc.perform(assignToSelf(owner, ownerCsrf, reportId)).andExpect(status().isOk());
    if (resultType == ReportResultType.ACTION_APPLIED) {
      applyLinkedWarning(owner, ownerCsrf, reportId, targetId);
    }
    var admin = login(ADMIN_LOGIN_ID);
    var otherManager = login(otherLogin);

    mvc.perform(resolveReport(admin, readCsrf(admin), reportId, resultType))
        .andExpect(status().isForbidden());
    mvc.perform(resolveReport(otherManager, readCsrf(otherManager), reportId, resultType))
        .andExpect(status().isForbidden());
    assertThat(readResolution(reportId)).isEqualTo(new StoredResolution(ReportStatus.UNDER_REVIEW, null, null));
  }

  @Test
  @DisplayName("결과 확정의 CSRF 누락과 다른 세션 토큰은 403이고 검토 중 상태를 유지한다")
  void rejectsResolutionWithoutMatchingCsrf() throws Exception {
    long reportId = insertReport(signUp("처리 대상"), INCIDENT_NICKNAME,
        ReportType.BUG_ABUSE, ReportStatus.UNDER_REVIEW, CREATED_AT);
    var admin = login(ADMIN_LOGIN_ID);
    readCsrf(admin);
    var otherSessionCsrf = readCsrf(new MockHttpSession());

    mvc.perform(resolveReport(admin, reportId, ReportResultType.NO_ACTION)).andExpect(status().isForbidden());
    mvc.perform(resolveReport(admin, otherSessionCsrf, reportId, ReportResultType.NO_ACTION))
        .andExpect(status().isForbidden());
    assertThat(readResolution(reportId)).isEqualTo(new StoredResolution(ReportStatus.UNDER_REVIEW, null, null));
  }

  @Test
  @DisplayName("없는 신고의 결과를 확정하면 404를 반환한다")
  void rejectsResolutionForMissingReport() throws Exception {
    var admin = login(ADMIN_LOGIN_ID);

    mvc.perform(resolveReport(admin, readCsrf(admin), Long.MAX_VALUE, ReportResultType.NO_ACTION))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value(ErrorCode.REPORT_NOT_FOUND.getMessage()));
  }

  @Test
  @DisplayName("담당 매니저의 신고 원문 보관 제안은 201로 저장되고 중복 요청은 409다")
  void createsReportRetentionProposalAndRejectsDuplicate() throws Exception {
    long reportId = insertReport(signUp("신고 대상"), INCIDENT_NICKNAME, ReportType.BUG_ABUSE,
        ReportStatus.RECEIVED, CREATED_AT);
    String managerLogin = "report-retention-proposer";
    long managerId = registerManager(managerLogin);
    var manager = login(managerLogin);
    var csrf = readCsrf(manager);
    mvc.perform(assignToSelf(manager, csrf, reportId)).andExpect(status().isOk());
    String reason = "신고 원문을 처리 근거로 보관";

    var response = mvc.perform(retentionProposal(manager, csrf, reportId, Map.of("reason", " " + reason + " ")))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.code").value(201))
        .andExpect(jsonPath("$.data.decision").value("PROPOSED"))
        .andExpect(jsonPath("$.data.retentionId").isNumber())
        .andReturn().getResponse();
    var data = objectMapper.readTree(response.getContentAsByteArray()).path("data");
    long retentionId = data.path("retentionId").asLong();
    var proposedAt = Instant.parse(data.path("proposedAt").asString());
    assertThat(jdbc.query("""
        SELECT inquiry_id, report_id, inquiry_attachment_id, proposed_by_operator_id, proposal_reason,
            proposed_at, decision, decided_by_operator_id, decision_reason, decided_at, purge_at
        FROM case_evidence_retention WHERE id = ?
        """, (row, index) -> tuple(row.getObject(1, Long.class), row.getObject(2, Long.class),
        row.getObject(3, Long.class), row.getLong(4), row.getString(5),
        row.getObject(6, OffsetDateTime.class).toInstant(), row.getString(7),
        row.getObject(8, Long.class), row.getString(9), row.getObject(10), row.getObject(11)), retentionId))
        .containsExactly(tuple(null, reportId, null, managerId, reason, proposedAt, "PROPOSED",
            null, null, null, null));

    // 같은 자료의 다음 요청은 기존 제안의 사유와 시각까지 보존한다.
    String proposalsQuery = "SELECT * FROM case_evidence_retention ORDER BY id";
    var beforeDuplicate = jdbc.queryForList(proposalsQuery);
    assertThat(beforeDuplicate).hasSize(1);
    mvc.perform(retentionProposal(manager, csrf, reportId, Map.of("reason", "새로 보낸 사유")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.CASE_EVIDENCE_RETENTION_PROPOSAL_EXISTS.getMessage()));
    assertThat(jdbc.queryForList(proposalsQuery)).isEqualTo(beforeDuplicate);
    assertThat(readAssignment(reportId).status()).isEqualTo(ReportStatus.UNDER_REVIEW);
  }

  @Test
  @DisplayName("신고 원문 제안은 현재 담당 매니저의 유효한 CSRF와 사유를 요구한다")
  void validatesReportRetentionProposals() throws Exception {
    long targetId = signUp("신고 대상");
    long reportId = insertReport(targetId, INCIDENT_NICKNAME, ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT);
    long adminReportId = insertReport(targetId, INCIDENT_NICKNAME, ReportType.BUG_ABUSE,
        ReportStatus.UNDER_REVIEW, CREATED_AT);
    String managerLogin = "report-retention-owner";
    String otherLogin = "report-retention-other";
    registerManager(managerLogin);
    registerManager(otherLogin);
    var manager = login(managerLogin);
    var managerCsrf = readCsrf(manager);
    mvc.perform(assignToSelf(manager, managerCsrf, reportId)).andExpect(status().isOk());
    var otherManager = login(otherLogin);
    var admin = login(ADMIN_LOGIN_ID);
    var adminCsrf = readCsrf(admin);
    var body = Map.of("reason", "신고 원문 보관 제안");

    mvc.perform(retentionProposal(admin, adminCsrf, adminReportId, body)).andExpect(status().isForbidden());
    mvc.perform(retentionProposal(otherManager, readCsrf(otherManager), reportId, body))
        .andExpect(status().isForbidden());
    mvc.perform(retentionProposal(manager, reportId, body)).andExpect(status().isForbidden());
    mvc.perform(retentionProposal(manager, adminCsrf, reportId, body)).andExpect(status().isForbidden());

    List<Map<String, String>> invalidBodies = List.of(Map.of(), Map.of("reason", " \t "));
    for (var invalidBody : invalidBodies) {
      mvc.perform(retentionProposal(manager, managerCsrf, reportId, invalidBody)).andExpect(status().isBadRequest());
    }
    assertThat(jdbc.queryForObject("SELECT count(*) FROM case_evidence_retention", Long.class)).isZero();
  }

  @ParameterizedTest
  @EnumSource(value = Decision.class, names = {"APPROVED", "REJECTED"})
  @DisplayName("검토 중 신고 원문의 결정을 저장하고 신고 완료 시 승인된 원문에만 90일 기한을 적용한다")
  void decidesReportRetentionAndRecordsDeadlineWhenResolved(Decision decision) throws Exception {
    long reportId = insertReport(signUp("신고 대상"), INCIDENT_NICKNAME, ReportType.BUG_ABUSE,
        ReportStatus.RECEIVED, CREATED_AT);
    String managerLogin = "report-retention-decision-" + decision.name();
    registerManager(managerLogin);
    var manager = login(managerLogin);
    var managerCsrf = readCsrf(manager);
    long retentionId = assignAndProposeReportRetention(manager, managerCsrf, reportId);
    var admin = login(ADMIN_LOGIN_ID);
    var adminCsrf = readCsrf(admin);
    long adminId = adminOperatorId();
    String reason = "신고 원문 검토 결과";

    var result = mvc.perform(decideRetention(admin, adminCsrf, retentionId, decision, " " + reason + " ")).andReturn();
    Instant decidedAt = assertRetentionDecision(result, retentionId, decision, adminId, reason);
    assertThat(readResolution(reportId)).isEqualTo(new StoredResolution(ReportStatus.UNDER_REVIEW, null, null));

    seedReviewText(reportId);
    var resolution = mvc.perform(resolveReport(manager, managerCsrf, reportId, ReportResultType.NO_ACTION)).andReturn();
    Instant resolvedAt = assertResolutionResponse(resolution, reportId, ReportResultType.NO_ACTION);
    assertThat(readResolution(reportId))
        .isEqualTo(new StoredResolution(ReportStatus.RESOLVED, ReportResultType.NO_ACTION, resolvedAt));
    Instant purgeAt = decision == Decision.APPROVED ? resolvedAt.plus(Duration.ofDays(90)) : null;
    assertThat(readRetentionDecision(retentionId))
        .isEqualTo(new StoredRetentionDecision(decision, adminId, reason, decidedAt, purgeAt));

    mvc.perform(decideRetention(admin, adminCsrf, retentionId, decision, " " + reason + " "))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.CASE_EVIDENCE_RETENTION_ALREADY_DECIDED.getMessage()));
    assertThat(readRetentionDecision(retentionId))
        .isEqualTo(new StoredRetentionDecision(decision, adminId, reason, decidedAt, purgeAt));
  }

  @Test
  @DisplayName("같은 신고 제안의 승인·반려가 경합하면 200과 409가 한 건씩 반환되고 최초 결정만 저장된다")
  void acceptsOnlyOneConcurrentReportRetentionDecision() throws Exception {
    long reportId = insertReport(signUp("신고 대상"), INCIDENT_NICKNAME, ReportType.BUG_ABUSE,
        ReportStatus.RECEIVED, CREATED_AT);
    String managerLogin = "report-retention-decision-race";
    registerManager(managerLogin);
    var manager = login(managerLogin);
    long retentionId = assignAndProposeReportRetention(manager, readCsrf(manager), reportId);
    var approvingAdmin = login(ADMIN_LOGIN_ID);
    var rejectingAdmin = login(ADMIN_LOGIN_ID);
    String approvalReason = "신고 검토 근거 보관";
    String rejectionReason = "보관 필요성이 없는 원문";

    var responses = performConcurrentReportRequests(reportId,
        decideRetention(approvingAdmin, readCsrf(approvingAdmin), retentionId, Decision.APPROVED, approvalReason),
        decideRetention(rejectingAdmin, readCsrf(rejectingAdmin), retentionId, Decision.REJECTED, rejectionReason));

    assertThat(responses).extracting(response -> response.getResponse().getStatus())
        .containsExactlyInAnyOrder(HttpStatus.OK.value(), HttpStatus.CONFLICT.value());
    long adminId = adminOperatorId();
    if (responses.getFirst().getResponse().getStatus() == HttpStatus.OK.value()) {
      assertRetentionDecision(responses.getFirst(), retentionId, Decision.APPROVED, adminId, approvalReason);
      jsonPath("$.message").value(ErrorCode.CASE_EVIDENCE_RETENTION_ALREADY_DECIDED.getMessage())
          .match(responses.getLast());
    } else {
      assertRetentionDecision(responses.getLast(), retentionId, Decision.REJECTED, adminId, rejectionReason);
      jsonPath("$.message").value(ErrorCode.CASE_EVIDENCE_RETENTION_ALREADY_DECIDED.getMessage())
          .match(responses.getFirst());
    }
  }

  @ParameterizedTest(name = "신고자 삭제 여부 {0}")
  @ValueSource(booleans = {true, false})
  @DisplayName("신고자나 대상이 삭제된 완료 신고의 승인 원문은 관리자·현재 담당자만 기한 직전까지 볼 수 있다")
  void limitsApprovedReportEvidenceToAuthorizedOperatorsBeforePurgeAt(boolean deleteReporter) throws Exception {
    long targetId = signUp(INCIDENT_NICKNAME);
    long reportId = insertReport(targetId, INCIDENT_NICKNAME,
        ReportType.INAPPROPRIATE_TASK_TITLE, ReportStatus.RECEIVED, CREATED_AT);
    long incidentRoomId = 42L;
    transaction().executeWithoutResult(ignored -> jdbc.update("""
        UPDATE report SET room_id = ?, public_task_title = ?, description = ? WHERE id = ?
        """, incidentRoomId, INCIDENT_TASK_TITLE, REPORT_DESCRIPTION, reportId));
    seedReviewText(reportId);
    String managerLogin = "report-retained-assignee-" + deleteReporter;
    String otherLogin = "report-retained-other-" + deleteReporter;
    registerManager(managerLogin);
    registerManager(otherLogin);
    var manager = login(managerLogin);
    var managerCsrf = readCsrf(manager);
    var other = login(otherLogin);
    var admin = login(ADMIN_LOGIN_ID);
    var adminCsrf = readCsrf(admin);

    doReturn(CREATED_AT.plusMinutes(1).toInstant()).when(clock).instant();
    long retentionId = assignAndProposeReportRetention(manager, managerCsrf, reportId);
    mvc.perform(decideRetention(admin, adminCsrf, retentionId, Decision.APPROVED, "신고 판단 근거 보관"))
        .andExpect(status().isOk());
    Instant resolvedAt = CREATED_AT.plusMinutes(2).toInstant();
    Instant purgeAt = resolvedAt.plus(Duration.ofDays(90));
    doReturn(resolvedAt).when(clock).instant();
    var resolution = mvc.perform(resolveReport(manager, managerCsrf, reportId, ReportResultType.NO_ACTION)).andReturn();
    assertThat(assertResolutionResponse(resolution, reportId, ReportResultType.NO_ACTION)).isEqualTo(resolvedAt);
    assertThat(readRetentionDecision(retentionId).purgeAt()).isEqualTo(purgeAt);
    assertThat(guestDeletionService.deleteGuest(deleteReporter ? reporterId : targetId)).isTrue();

    doReturn(purgeAt.minusNanos(1)).when(clock).instant();
    assertResolvedReportDetail(admin, reportId, incidentRoomId);
    assertResolvedReportDetail(manager, reportId, incidentRoomId);
    mvc.perform(detail(other, reportId)).andExpect(status().isForbidden());

    doReturn(purgeAt).when(clock).instant();
    assertHiddenResolvedReportDetail(admin, reportId);
    assertHiddenResolvedReportDetail(manager, reportId);
    mvc.perform(resolveReport(manager, managerCsrf, reportId, ReportResultType.NO_ACTION))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.resolvedAt").value(resolvedAt.toString()))
        .andExpect(jsonPath("$.data.publicResult").value(nullValue()));
  }

  @Test
  @DisplayName("삭제된 신고 대상의 ID·신고 당시 닉네임은 목록과 검색에서 가리고 신고 번호로는 찾을 수 있다")
  void omitsDeletedReportTargetFromListsAndSearch() throws Exception {
    String historicalNickname = "공통 신고 당시 닉네임";
    long deletedTarget = signUp("삭제될 신고 대상");
    long activeTarget = signUp("정상 신고 대상");
    long deletedReport = insertReport(deletedTarget, historicalNickname,
        ReportType.BUG_ABUSE, ReportStatus.RESOLVED, CREATED_AT);
    long activeReport = insertReport(activeTarget, historicalNickname,
        ReportType.BUG_ABUSE, ReportStatus.RECEIVED, CREATED_AT);
    var admin = login(ADMIN_LOGIN_ID);

    assertReportIds(list(admin).param("targetNickname", historicalNickname), activeReport, deletedReport);
    assertReportIds(list(admin).param("targetGuestId", Long.toString(deletedTarget)), deletedReport);
    assertThat(guestDeletionService.deleteGuest(deletedTarget)).isTrue();
    assertThat(jdbc.queryForObject("SELECT target_nickname FROM report WHERE id = ?", String.class, deletedReport))
        .isEqualTo(historicalNickname);

    assertReportIds(list(admin).param("reportId", Long.toString(deletedReport)), deletedReport)
        .andExpect(jsonPath("$.data.reports[0].accountDeleted").value(true))
        .andExpect(jsonPath("$.data.reports[0].resolvedAt").value(CREATED_AT.plusMinutes(2).toInstant().toString()))
        .andExpect(jsonPath("$.data.reports[0].target.guestId").value(nullValue()))
        .andExpect(jsonPath("$.data.reports[0].target.nickname").value(nullValue()));
    assertReportIds(list(admin).param("targetGuestId", Long.toString(deletedTarget)))
        .andExpect(jsonPath("$.data.totalElements").value(0));
    assertReportIds(list(admin).param("targetNickname", historicalNickname), activeReport)
        .andExpect(jsonPath("$.data.reports[0].target.guestId").value(activeTarget))
        .andExpect(jsonPath("$.data.reports[0].target.nickname").value(historicalNickname));
    assertReportIds(list(admin).param("targetNickname", historicalNickname).param("size", "1").param("page", "1"))
        .andExpect(jsonPath("$.data.totalElements").value(1));
  }

  private long assignAndProposeReportRetention(MockHttpSession session, CsrfHeader csrf, long reportId) throws Exception {
    mvc.perform(assignToSelf(session, csrf, reportId)).andExpect(status().isOk());
    var response = mvc.perform(retentionProposal(session, csrf, reportId, Map.of("reason", "신고 원문 보관 제안")))
        .andExpect(status().isCreated()).andReturn().getResponse();
    return objectMapper.readTree(response.getContentAsByteArray()).path("data").path("retentionId").asLong();
  }

  private MockHttpServletRequestBuilder decideRetention(MockHttpSession session, CsrfHeader csrf, long retentionId,
      Decision decision, String reason) {
    return post(RETENTION_DECISION_PATH, retentionId).secure(true).session(session).header(csrf.name(), csrf.token())
        .contentType(MediaType.APPLICATION_JSON)
        .content(objectMapper.writeValueAsString(Map.of("decision", decision.name(), "reason", reason)));
  }

  private Instant assertRetentionDecision(MvcResult result, long retentionId, Decision decision, long adminId,
      String reason) throws Exception {
    status().isOk().match(result);
    jsonPath("$.code").value(200).match(result);
    jsonPath("$.data.retentionId").value(retentionId).match(result);
    jsonPath("$.data.decision").value(decision.name()).match(result);
    jsonPath("$.data.decidedByOperatorId").value(adminId).match(result);
    jsonPath("$.data.decisionReason").value(reason).match(result);
    jsonPath("$.data.purgeAt").value(nullValue()).match(result);
    var data = objectMapper.readTree(result.getResponse().getContentAsByteArray()).path("data");
    Instant decidedAt = Instant.parse(data.path("decidedAt").asString());
    assertThat(readRetentionDecision(retentionId))
        .isEqualTo(new StoredRetentionDecision(decision, adminId, reason, decidedAt, null));
    return decidedAt;
  }

  private StoredRetentionDecision readRetentionDecision(long retentionId) {
    return jdbc.queryForObject("""
        SELECT decision, decided_by_operator_id, decision_reason, decided_at, purge_at
        FROM case_evidence_retention WHERE id = ?
        """, (row, index) -> {
      var purgeAt = row.getObject("purge_at", OffsetDateTime.class);
      return new StoredRetentionDecision(Decision.valueOf(row.getString("decision")),
          row.getLong("decided_by_operator_id"), row.getString("decision_reason"),
          row.getObject("decided_at", OffsetDateTime.class).toInstant(), purgeAt == null ? null : purgeAt.toInstant());
    }, retentionId);
  }

  private MockHttpServletRequestBuilder retentionProposal(MockHttpSession session, long reportId, Map<String, ?> body) {
    return post(RETENTION_PROPOSAL_PATH, reportId).secure(true).session(session)
        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
  }

  private MockHttpServletRequestBuilder retentionProposal(MockHttpSession session, CsrfHeader csrf, long reportId,
      Map<String, ?> body) {
    return retentionProposal(session, reportId, body).header(csrf.name(), csrf.token());
  }

  private long signUp(String nickname) {
    String token = guestService.guestSignUp(new GuestSignUpRequest(nickname, null, null));
    return authService.validateHttpSession(token);
  }

  private long registerManager(String loginId) {
    var manager = OperatorAccount.createManager(signUp("신고 매니저"));
    manager.registerManagerCredentials(loginId, passwordEncoder.encode(OPERATOR_PASSWORD));
    return operatorAccounts.saveAndFlush(manager).getOperatorId();
  }

  private long adminOperatorId() {
    return operatorAccounts.findByLoginId(ADMIN_LOGIN_ID).orElseThrow().getOperatorId();
  }

  private long insertReport(long targetGuestId, String targetNickname, ReportType type, ReportStatus status,
      OffsetDateTime createdAt) {
    Long assigneeId = status == ReportStatus.RECEIVED ? null : adminOperatorId();
    OffsetDateTime assignedAt = assigneeId == null ? null : createdAt.plusMinutes(1);
    OffsetDateTime resolvedAt = status == ReportStatus.RESOLVED ? createdAt.plusMinutes(2) : null;
    String resultType = status == ReportStatus.RESOLVED ? ReportResultType.NO_ACTION.name() : null;
    return transaction().execute(ignored -> jdbc.queryForObject("""
        INSERT INTO report (reporter_guest_id, target_guest_id, target_nickname, type, status,
            occurred_at, created_at, assignee_operator_id, assigned_at, resolved_at, result_type)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        RETURNING id
        """, Long.class, reporterId, targetGuestId, targetNickname, type.name(), status.name(),
        createdAt, createdAt, assigneeId, assignedAt, resolvedAt, resultType));
  }

  private MockHttpSession login(String loginId) throws Exception {
    var session = new MockHttpSession();
    var csrf = readCsrf(session);
    var result = mvc.perform(post(ADMIN_AUTH_PATH + "/login").secure(true).session(session)
            .header(csrf.name(), csrf.token())
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("loginId", loginId, "password", OPERATOR_PASSWORD))))
        .andExpect(status().isNoContent())
        .andReturn();
    return (MockHttpSession) result.getRequest().getSession(false);
  }

  private CsrfHeader readCsrf(MockHttpSession session) throws Exception {
    var response = mvc.perform(get(ADMIN_AUTH_PATH + "/csrf").secure(true).session(session))
        .andExpect(status().isOk()).andReturn().getResponse();
    var data = objectMapper.readTree(response.getContentAsByteArray()).path("data");
    return new CsrfHeader(data.path("headerName").asString(), data.path("token").asString());
  }

  private MockHttpServletRequestBuilder list(MockHttpSession session) {
    return get(PATH).secure(true).session(session);
  }

  private MockHttpServletRequestBuilder detail(MockHttpSession session, long reportId) {
    return get(DETAIL_PATH, reportId).secure(true).session(session);
  }

  private MockHttpServletRequestBuilder assignToSelf(MockHttpSession session, CsrfHeader csrf, long reportId) {
    return put(ASSIGNMENT_PATH, reportId).secure(true).session(session).header(csrf.name(), csrf.token());
  }

  private MockHttpServletRequestBuilder patchReview(MockHttpSession session, long reportId, String body) {
    return patch(REVIEW_PATH, reportId).secure(true).session(session).contentType(MediaType.APPLICATION_JSON).content(body);
  }

  private MockHttpServletRequestBuilder patchReview(MockHttpSession session, CsrfHeader csrf, long reportId, String body) {
    return patchReview(session, reportId, body).header(csrf.name(), csrf.token());
  }

  private MockHttpServletRequestBuilder resolveReport(MockHttpSession session, long reportId,
      ReportResultType resultType) {
    return post(RESOLUTION_PATH, reportId).secure(true).session(session).contentType(MediaType.APPLICATION_JSON)
        .content(objectMapper.writeValueAsString(Map.of("resultType", resultType.name())));
  }

  private MockHttpServletRequestBuilder resolveReport(MockHttpSession session, CsrfHeader csrf, long reportId,
      ReportResultType resultType) {
    return resolveReport(session, reportId, resultType).header(csrf.name(), csrf.token());
  }

  private long applyLinkedWarning(MockHttpSession session, CsrfHeader csrf, long reportId, long targetId)
      throws Exception {
    var response = mvc.perform(post(SANCTIONS_PATH, targetId).secure(true).session(session)
            .header(csrf.name(), csrf.token()).contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(
                Map.of("type", "WARNING", "reason", "신고 검토 결과 경고", "reportId", reportId))))
        .andExpect(status().isCreated()).andReturn().getResponse();
    return objectMapper.readTree(response.getContentAsByteArray()).path("data").path("sanctionId").asLong();
  }

  private void seedReviewText(long reportId) {
    transaction().executeWithoutResult(ignored -> jdbc.update("""
        UPDATE report SET internal_review = ?, public_result = ? WHERE id = ?
        """, INTERNAL_REVIEW, PUBLIC_RESULT, reportId));
  }

  private StoredReview readReview(long reportId) {
    return jdbc.queryForObject("""
        SELECT status, internal_review, public_result FROM report WHERE id = ?
        """, (row, index) -> new StoredReview(ReportStatus.valueOf(row.getString("status")),
        row.getString("internal_review"), row.getString("public_result")), reportId);
  }

  private Instant assertAssignmentResponse(MvcResult result, long reportId, long operatorId) throws Exception {
    status().isOk().match(result);
    jsonPath("$.data.reportId").value(reportId).match(result);
    jsonPath("$.data.status").value(ReportStatus.UNDER_REVIEW.name()).match(result);
    jsonPath("$.data.assigneeOperatorId").value(operatorId).match(result);
    return Instant.parse(objectMapper.readTree(result.getResponse().getContentAsByteArray())
        .path("data").path("assignedAt").asString());
  }

  private StoredAssignment readAssignment(long reportId) {
    return jdbc.queryForObject("""
        SELECT status, assignee_operator_id, assigned_at FROM report WHERE id = ?
        """, (row, index) -> {
      var assignedAt = row.getObject("assigned_at", OffsetDateTime.class);
      return new StoredAssignment(ReportStatus.valueOf(row.getString("status")),
          row.getObject("assignee_operator_id", Long.class), assignedAt == null ? null : assignedAt.toInstant());
    }, reportId);
  }

  private Instant assertResolutionResponse(MvcResult result, long reportId, ReportResultType resultType) throws Exception {
    status().isOk().match(result);
    jsonPath("$.data.reportId").value(reportId).match(result);
    jsonPath("$.data.status").value(ReportStatus.RESOLVED.name()).match(result);
    jsonPath("$.data.resultType").value(resultType.name()).match(result);
    jsonPath("$.data.publicResult").value(PUBLIC_RESULT).match(result);
    return Instant.parse(objectMapper.readTree(result.getResponse().getContentAsByteArray())
        .path("data").path("resolvedAt").asString());
  }

  private StoredResolution readResolution(long reportId) {
    return jdbc.queryForObject("""
        SELECT status, result_type, resolved_at FROM report WHERE id = ?
        """, (row, index) -> {
      String resultType = row.getString("result_type");
      var resolvedAt = row.getObject("resolved_at", OffsetDateTime.class);
      return new StoredResolution(ReportStatus.valueOf(row.getString("status")),
          resultType == null ? null : ReportResultType.valueOf(resultType),
          resolvedAt == null ? null : resolvedAt.toInstant());
    }, reportId);
  }

  private List<MvcResult> performConcurrentReportRequests(long reportId, MockHttpServletRequestBuilder firstRequest,
      MockHttpServletRequestBuilder secondRequest) throws Exception {
    try (var executor = Executors.newFixedThreadPool(2)) {
      var requests = transaction().execute(ignored -> {
        // 테스트가 신고 행을 먼저 잠그고 두 요청이 PostgreSQL에서 모두 기다린 뒤 해제한다.
        jdbc.queryForObject("SELECT id FROM report WHERE id = ? FOR UPDATE", Long.class, reportId);
        var first = executor.submit(() -> mvc.perform(firstRequest).andReturn());
        var second = executor.submit(() -> mvc.perform(secondRequest).andReturn());
        await("두 신고 요청의 행 잠금 대기").pollInSameThread().atMost(10, SECONDS)
            .until(() -> countRequestsWaitingForReportLock() == 2L);
        return List.of(first, second);
      });
      return List.of(requests.getFirst().get(10, SECONDS), requests.getLast().get(10, SECONDS));
    }
  }

  private long countRequestsWaitingForReportLock() {
    // 첫 번째 요청 뒤에 줄을 선 두 번째 요청까지 같은 잠금의 대기자로 센다.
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

  private ResultActions assertResolvedReportDetail(MockHttpSession session, long reportId, long incidentRoomId)
      throws Exception {
    return mvc.perform(detail(session, reportId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.reportId").value(reportId))
        .andExpect(jsonPath("$.data.status").value("RESOLVED"))
        .andExpect(jsonPath("$.data.description").value(REPORT_DESCRIPTION))
        .andExpect(jsonPath("$.data.incident.occurredAt").value(CREATED_AT.toInstant().toString()))
        .andExpect(jsonPath("$.data.incident.roomId").value(incidentRoomId))
        .andExpect(jsonPath("$.data.incident.targetNickname").value(INCIDENT_NICKNAME))
        .andExpect(jsonPath("$.data.incident.publicTaskTitle").value(INCIDENT_TASK_TITLE))
        .andExpect(jsonPath("$.data.internalReview").value(INTERNAL_REVIEW))
        .andExpect(jsonPath("$.data.resultType").value("NO_ACTION"))
        .andExpect(jsonPath("$.data.publicResult").value(PUBLIC_RESULT))
        .andExpect(jsonPath("$.data.resolvedAt").value(CREATED_AT.plusMinutes(2).toInstant().toString()));
  }

  private void assertHiddenResolvedReportDetail(MockHttpSession session, long reportId) throws Exception {
    mvc.perform(detail(session, reportId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.reportId").value(reportId))
        .andExpect(jsonPath("$.data.status").value(ReportStatus.RESOLVED.name()))
        .andExpect(jsonPath("$.data.resultType").value(ReportResultType.NO_ACTION.name()))
        .andExpect(jsonPath("$.data.resolvedAt").value(CREATED_AT.plusMinutes(2).toInstant().toString()))
        .andExpect(jsonPath("$.data.incident.occurredAt").value(CREATED_AT.toInstant().toString()))
        .andExpect(jsonPath("$.data.description").value(nullValue()))
        .andExpect(jsonPath("$.data.incident.roomId").value(nullValue()))
        .andExpect(jsonPath("$.data.incident.targetNickname").value(nullValue()))
        .andExpect(jsonPath("$.data.incident.publicTaskTitle").value(nullValue()))
        .andExpect(jsonPath("$.data.internalReview").value(nullValue()))
        .andExpect(jsonPath("$.data.publicResult").value(nullValue()))
        .andExpect(jsonPath("$.data.currentTarget").value(nullValue()));
  }

  private ResultActions assertReportIds(MockHttpServletRequestBuilder request, long... reportIds) throws Exception {
    var response = mvc.perform(request)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.reports", hasSize(reportIds.length)));
    for (int i = 0; i < reportIds.length; i++) {
      response.andExpect(jsonPath("$.data.reports[" + i + "].reportId").value(reportIds[i]));
    }
    return response;
  }

  private TransactionTemplate transaction() {
    return new TransactionTemplate(transactionManager);
  }

  private static String jdbcUrl() {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  private record CsrfHeader(String name, String token) {
  }

  private record StoredAssignment(ReportStatus status, Long assigneeOperatorId, Instant assignedAt) {
  }

  private record StoredReview(ReportStatus status, String internalReview, String publicResult) {
  }

  private record StoredResolution(ReportStatus status, ReportResultType resultType, Instant resolvedAt) {
  }

  private record StoredRetentionDecision(Decision decision, long operatorId, String reason, Instant decidedAt,
                                         Instant purgeAt) {
  }
}
