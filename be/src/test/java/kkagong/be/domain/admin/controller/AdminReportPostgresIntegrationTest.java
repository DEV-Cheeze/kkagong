package kkagong.be.domain.admin.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.dto.request.ProfileUpdateRequest;
import kkagong.be.domain.guest.service.AuthService;
import kkagong.be.domain.guest.service.GuestDeletionService;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.domain.report.enums.ReportResultType;
import kkagong.be.domain.report.enums.ReportStatus;
import kkagong.be.domain.report.enums.ReportType;
import kkagong.be.domain.todo.dto.request.TodoCreateRequest;
import kkagong.be.domain.todo.service.TodoCommandService;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.room.RoomParticipant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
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
class AdminReportPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final String SCHEMA = "admin_report_test_" + UUID.randomUUID().toString().replace("-", "");
  private static final String PATH = "/api/v1/admin/reports";
  private static final String DETAIL_PATH = PATH + "/{reportId}";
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
    transaction().executeWithoutResult(ignored -> jdbc.update("DELETE FROM report"));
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
  @DisplayName("대상의 닉네임 변경·퇴장·계정 삭제 후에도 신고 당시 정보와 검토 결과를 유지한다")
  void retainsReportSnapshotAndResultAsCurrentTargetChanges() throws Exception {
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
      assertResolvedReportDetail(admin, reportId, roomId)
          .andExpect(jsonPath("$.data.currentTarget").value(nullValue()));
    } finally {
      roomManager.removeParticipation(targetId);
    }
  }

  private long signUp(String nickname) {
    String token = guestService.guestSignUp(new GuestSignUpRequest(nickname, null, null));
    return authService.validateToken(token);
  }

  private long registerManager(String loginId) {
    var manager = OperatorAccount.createManager(signUp("신고 매니저"));
    manager.registerManagerCredentials(loginId, passwordEncoder.encode(OPERATOR_PASSWORD));
    return operatorAccounts.saveAndFlush(manager).getOperatorId();
  }

  private long insertReport(long targetGuestId, String targetNickname, ReportType type, ReportStatus status,
      OffsetDateTime createdAt) {
    Long assigneeId = status == ReportStatus.RECEIVED ? null
        : operatorAccounts.findByLoginId(ADMIN_LOGIN_ID).orElseThrow().getOperatorId();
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
    var csrfResponse = mvc.perform(get(ADMIN_AUTH_PATH + "/csrf").secure(true).session(session))
        .andExpect(status().isOk())
        .andReturn().getResponse();
    var csrf = objectMapper.readTree(csrfResponse.getContentAsByteArray()).path("data");
    var result = mvc.perform(post(ADMIN_AUTH_PATH + "/login").secure(true).session(session)
            .header(csrf.path("headerName").asString(), csrf.path("token").asString())
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("loginId", loginId, "password", OPERATOR_PASSWORD))))
        .andExpect(status().isNoContent())
        .andReturn();
    return (MockHttpSession) result.getRequest().getSession(false);
  }

  private MockHttpServletRequestBuilder list(MockHttpSession session) {
    return get(PATH).secure(true).session(session);
  }

  private MockHttpServletRequestBuilder detail(MockHttpSession session, long reportId) {
    return get(DETAIL_PATH, reportId).secure(true).session(session);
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
}
