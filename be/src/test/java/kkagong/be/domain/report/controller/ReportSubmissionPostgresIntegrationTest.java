package kkagong.be.domain.report.controller;

import static kkagong.be.domain.notification.enums.GuestNotificationType.REPORT_RECEIVED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.service.AuthService;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.domain.notification.GuestNotificationTestSupport;
import kkagong.be.domain.report.enums.ReportType;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.room.RoomParticipant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(properties = {
    "spring.jpa.show-sql=false",
    "kkagong.guest.expiration-cleanup-cron=-",
    "kkagong.guest.access-ip-cleanup-cron=-",
    "kkagong.network.trusted-proxies="
})
@AutoConfigureMockMvc
@ActiveProfiles("postgresql")
@Import(GuestNotificationTestSupport.class)
@ExtendWith(OutputCaptureExtension.class)
class ReportSubmissionPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final String SCHEMA = "report_api_" + UUID.randomUUID().toString().replace("-", "");
  private static final String PATH = "/api/v1/reports";
  private static final String TODOS_PATH = "/api/v1/todos";
  private static final String DISPLAY_SETTINGS_PATH = "/api/v1/guests/me/display-settings";
  private static final String TARGET_NICKNAME = "신고 대상";
  private static final String TASK_TITLE = "신고 시점의 현재 작업";
  private static final String DESCRIPTION = "신고한 상황에 대한 상세 설명입니다.";

  @Autowired
  private MockMvc mvc;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private ObjectMapper objectMapper;

  @Autowired
  private GuestService guestService;

  @Autowired
  private AuthService authService;

  @Autowired
  private RoomManager roomManager;

  @Autowired
  private GuestNotificationTestSupport notifications;

  private final Set<Long> seatedGuestIds = new HashSet<>();

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", ReportSubmissionPostgresIntegrationTest::jdbcUrl);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
  }

  @AfterEach
  void releaseTestSeats() {
    seatedGuestIds.forEach(roomManager::removeParticipation);
  }

  @AfterAll
  static void dropTestSchema() {
    var cleanup = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  @DisplayName("같은 방의 대상은 201로 접수되고 신고 설명과 당시 공개 정보가 저장된다")
  void acceptsReportForParticipantInSameRoom() throws Exception {
    var pair = joinSameRoom();
    selectTaskWithSharing(pair.target(), true);

    long reportId = submitAndReadId(pair.reporter(), pair.targetSeat().participationId(), ReportType.OTHER, DESCRIPTION);

    var saved = jdbc.queryForMap("""
        SELECT reporter_guest_id, target_guest_id, status, type, description, room_id, target_nickname, public_task_title
        FROM report WHERE id = ?
        """, reportId);
    assertThat(saved)
        .containsEntry("reporter_guest_id", pair.reporter().id())
        .containsEntry("target_guest_id", pair.target().id())
        .containsEntry("status", "RECEIVED")
        .containsEntry("type", ReportType.OTHER.name())
        .containsEntry("description", DESCRIPTION)
        .containsEntry("room_id", pair.targetSeat().roomId())
        .containsEntry("target_nickname", TARGET_NICKNAME)
        .containsEntry("public_task_title", TASK_TITLE);
    notifications.assertOnlyRecipient(REPORT_RECEIVED, reportId, pair.reporter().id());
  }

  @Test
  @DisplayName("신고 접수가 커밋에서 실패하면 신고와 접수 알림이 저장되지 않는다")
  void doesNotNotifyWhenReportSubmissionRollsBack() throws Exception {
    var pair = joinSameRoom();
    notifications.rejectSourceCommit("report");
    try {
      var failed = mvc.perform(reportRequest(pair.targetSeat().participationId(), ReportType.OTHER.name(), DESCRIPTION)
              .cookie(pair.reporter().cookie()))
          .andExpect(status().isInternalServerError()).andReturn();

      assertThat(failed.getResolvedException()).hasStackTraceContaining("reject_test_notification_source_commit");
      assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM report WHERE reporter_guest_id = ?",
          Long.class, pair.reporter().id())).isZero();
      notifications.assertNoNotification(REPORT_RECEIVED, pair.reporter().id());
    } finally {
      notifications.restoreSourceCommit("report");
    }
  }

  @Test
  @DisplayName("접수 알림의 PostgreSQL 저장이 실패해도 신고 접수는 201로 성공한다")
  void acceptsReportWhenNotificationInsertFails(CapturedOutput output) throws Exception {
    var pair = joinSameRoom();
    long reporterId = pair.reporter().id();
    notifications.rejectNotificationInsert(REPORT_RECEIVED, reporterId);
    try {
      long reportId = submitAndReadId(pair.reporter(), pair.targetSeat().participationId(), ReportType.OTHER, DESCRIPTION);

      assertThat(jdbc.queryForMap("SELECT reporter_guest_id, status FROM report WHERE id = ?", reportId))
          .containsEntry("reporter_guest_id", reporterId).containsEntry("status", "RECEIVED");
      notifications.assertNoNotification(REPORT_RECEIVED, reporterId);
      assertThat(output).contains("게스트 알림 저장 실패. guestId=" + reporterId + ", type=REPORT_RECEIVED, sourceId=" + reportId)
          .contains("reject_test_notification_insert");
    } finally {
      notifications.restoreNotificationInsert();
    }
  }

  @Test
  @DisplayName("공개 설정이 꺼진 대상의 현재 작업명은 신고에 null로 저장된다")
  void storesNullForPrivateTaskTitle() throws Exception {
    var pair = joinSameRoom();
    selectTaskWithSharing(pair.target(), false);

    long reportId = submitAndReadId(pair.reporter(), pair.targetSeat().participationId(),
        ReportType.INAPPROPRIATE_TASK_TITLE, null);

    assertThat(jdbc.queryForObject("SELECT public_task_title FROM report WHERE id = ?", String.class, reportId)).isNull();
  }

  @Test
  @DisplayName("게스트 쿠키가 없으면 401을 반환하고 신고를 저장하지 않는다")
  void rejectsRequestWithoutGuestCookie() throws Exception {
    var pair = joinSameRoom();

    assertRejected(reportRequest(pair.targetSeat().participationId(), ReportType.INAPPROPRIATE_NICKNAME.name(), null),
        HttpStatus.UNAUTHORIZED);
  }

  @Test
  @DisplayName("다른 방의 참여자를 지정하면 403을 반환한다")
  void rejectsParticipantInDifferentRoom() throws Exception {
    var reporter = signUp("신고자");
    seat(reporter, roomManager.generateRoom().getRoomId(), 0);
    var target = seat(signUp(TARGET_NICKNAME), roomManager.generateRoom().getRoomId(), 0);

    assertRejected(reportRequest(target.participationId(), ReportType.INAPPROPRIATE_NICKNAME.name(), null)
        .cookie(reporter.cookie()), HttpStatus.FORBIDDEN);
  }

  @Test
  @DisplayName("본인의 참여 ID를 지정하면 403을 반환한다")
  void rejectsSelfReport() throws Exception {
    var pair = joinSameRoom();

    assertRejected(reportRequest(pair.reporterSeat().participationId(), ReportType.INAPPROPRIATE_NICKNAME.name(), null)
        .cookie(pair.reporter().cookie()), HttpStatus.FORBIDDEN);
  }

  @Test
  @DisplayName("대상이 같은 방과 좌석에 다시 들어와도 이전 참여 ID는 403이고 새 참여 ID는 접수된다")
  void rejectsPreviousParticipationAfterTargetRejoinsSameSeat() throws Exception {
    var pair = joinSameRoom();
    var previousSeat = pair.targetSeat();

    assertThat(roomManager.removeParticipation(pair.target().id())).contains(previousSeat);
    var currentSeat = seat(pair.target(), previousSeat.roomId(), previousSeat.seatIndex());
    assertThat(currentSeat.participationId()).isNotEqualTo(previousSeat.participationId());

    assertRejected(reportRequest(previousSeat.participationId(), ReportType.INAPPROPRIATE_NICKNAME.name(), null)
        .cookie(pair.reporter().cookie()), HttpStatus.FORBIDDEN);
    submitAndReadId(pair.reporter(), currentSeat.participationId(), ReportType.INAPPROPRIATE_NICKNAME, null);
  }

  @ParameterizedTest(name = "입력 {index}")
  @NullAndEmptySource
  @ValueSource(strings = {" \t\n"})
  @DisplayName("OTHER에서 상세 설명이 누락되거나 공백이면 400을 반환한다")
  void rejectsOtherReportWithoutDescription(String description) throws Exception {
    var pair = joinSameRoom();

    assertRejected(reportRequest(pair.targetSeat().participationId(), ReportType.OTHER.name(), description)
        .cookie(pair.reporter().cookie()), HttpStatus.BAD_REQUEST);
  }

  @ParameterizedTest(name = "입력 {index}")
  @MethodSource("invalidReportTypes")
  @DisplayName("유형 누락·미지원 값·숫자·배열은 400을 반환한다")
  void rejectsInvalidReportType(Object type) throws Exception {
    var pair = joinSameRoom();

    assertRejected(reportRequest(pair.targetSeat().participationId(), type, DESCRIPTION)
        .cookie(pair.reporter().cookie()), HttpStatus.BAD_REQUEST);
  }

  private static Stream<Arguments> invalidReportTypes() {
    return Stream.of(Arguments.of((Object) null), Arguments.of("UNSUPPORTED"), Arguments.of(0),
        Arguments.of(List.of(ReportType.OTHER.name(), ReportType.BUG_ABUSE.name())));
  }

  private RoomPair joinSameRoom() {
    var reporter = signUp("신고자");
    var target = signUp(TARGET_NICKNAME);
    long roomId = roomManager.generateRoom().getRoomId();
    return new RoomPair(reporter, seat(reporter, roomId, 0), target, seat(target, roomId, 1));
  }

  private GuestSession signUp(String nickname) {
    String token = guestService.guestSignUp(new GuestSignUpRequest(nickname, null, null));
    return new GuestSession(authService.validateHttpSession(token), new Cookie("guestId", token));
  }

  private RoomParticipant seat(GuestSession guest, long roomId, int seatIndex) {
    var participant = new RoomParticipant(UUID.randomUUID(), guest.id(), roomId, seatIndex, Instant.now());
    roomManager.addParticipation(participant);
    seatedGuestIds.add(guest.id());
    return participant;
  }

  private void selectTaskWithSharing(GuestSession owner, boolean share) throws Exception {
    var created = mvc.perform(post(TODOS_PATH).secure(true).cookie(owner.cookie())
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("title", TASK_TITLE, "createRequestId", UUID.randomUUID()))))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.data.todoId").isNumber())
        .andReturn();
    mvc.perform(put(TODOS_PATH + "/current").secure(true).cookie(owner.cookie())
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("todoId", createdId(created, "todoId")))))
        .andExpect(status().isNoContent());
    mvc.perform(patch(DISPLAY_SETTINGS_PATH).secure(true).cookie(owner.cookie())
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("shareCurrentTask", share))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.shareCurrentTask").value(share));
  }

  private MockHttpServletRequestBuilder reportRequest(UUID targetParticipationId, Object type, String description) {
    Map<String, Object> body = new HashMap<>();
    body.put("targetParticipationId", targetParticipationId);
    if (type != null) {
      body.put("type", type);
    }
    if (description != null) {
      body.put("description", description);
    }
    return post(PATH).secure(true).contentType(MediaType.APPLICATION_JSON)
        .content(objectMapper.writeValueAsString(body));
  }

  private long submitAndReadId(GuestSession reporter, UUID targetParticipationId, ReportType type, String description)
      throws Exception {
    var response = mvc.perform(reportRequest(targetParticipationId, type.name(), description).cookie(reporter.cookie()))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.code").value(201))
        .andExpect(jsonPath("$.data.reportId").isNumber())
        .andExpect(jsonPath("$.data.status").value("RECEIVED"))
        .andReturn();
    return createdId(response, "reportId");
  }

  private long createdId(MvcResult result, String field) {
    return objectMapper.readTree(result.getResponse().getContentAsByteArray()).path("data").path(field).asLong();
  }

  private void assertRejected(MockHttpServletRequestBuilder request, HttpStatus expectedStatus) throws Exception {
    var before = jdbc.queryForObject("SELECT count(*) FROM report", Long.class);
    mvc.perform(request)
        .andExpect(status().is(expectedStatus.value()))
        .andExpect(jsonPath("$.code").value(expectedStatus.value()));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM report", Long.class)).isEqualTo(before);
  }

  private static String jdbcUrl() {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  private record GuestSession(long id, Cookie cookie) {
  }

  private record RoomPair(GuestSession reporter, RoomParticipant reporterSeat, GuestSession target,
                          RoomParticipant targetSeat) {
  }
}
