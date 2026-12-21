package kkagong.be.domain.todo.controller;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntSupplier;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.service.FocusSettlementService;
import kkagong.be.domain.guest.service.InMemoryVisitStore;
import kkagong.be.domain.timer.entity.TimerDurations;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.domain.todo.service.TodoWriteExecutor;
import kkagong.be.global.exception.ErrorCode;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:todo-query;MODE=PostgreSQL;LOCK_TIMEOUT=10000",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.datasource.hikari.auto-commit=true",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.show-sql=false",
    "spring.flyway.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TodoQueryIntegrationTest.FixedClockConfig.class)
class TodoQueryIntegrationTest {

  private static final String TODOS_URL = "/api/v1/todos";
  private static final String CURRENT_TODO_URL = TODOS_URL + "/current";
  private static final String COMPLETION_RECORDS_URL = TODOS_URL + "/completion-records";
  private static final String TIMER_URL = "/api/v1/timer";
  private static final String FOCUS_SUMMARY_URL = "/api/v1/guests/me/focus-summary";
  private static final String COOKIE_NAME = "guestId";
  // UTC는 12월 2일이고 서울은 12월 3일인 시각에서 기본 조회일을 검증한다.
  private static final Instant NOW = Instant.parse("2026-12-02T15:01:00Z");
  private static final LocalDate SEOUL_TODAY = LocalDate.of(2026, 12, 3);
  private static final LocalDate PAST_DATE = LocalDate.of(2026, 12, 2);
  private static final String ORIGINAL_TITLE = "기존 제목";
  private static final LocalTime REFERENCE_START_TIME = LocalTime.of(23, 0);
  private static final LocalTime REFERENCE_END_TIME = LocalTime.of(1, 0);

  @Autowired
  private MockMvc mockMvc;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Autowired
  private TransactionTemplate transactionTemplate;

  @Autowired
  private TodoWriteExecutor todoWriteExecutor;

  @Autowired
  private InMemoryTimerStore timerStore;

  @Autowired
  private FocusSettlementService focusSettlementService;

  @Autowired
  private InMemoryVisitStore visitStore;

  @MockitoSpyBean(name = "todoQueryClock")
  private Clock todoQueryClock;

  @Test
  void defaultsToTodayInSeoulWhenDateIsOmitted() throws Exception {
    GuestSession session = signUp("서울오늘게스트");
    insertTodo(session.guestId(), PAST_DATE, 1, "UTC 날짜의 할 일");
    insertTodo(session.guestId(), SEOUL_TODAY, 1, "서울 날짜의 할 일");

    mockMvc.perform(get(TODOS_URL).secure(true).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.date").value(SEOUL_TODAY.toString()))
        .andExpect(jsonPath("$.data.todos[*].title").value(contains("서울 날짜의 할 일")));
  }

  @Test
  void returnsOnlyOwnTodosForRequestedPastDateInOrder() throws Exception {
    GuestSession session = signUp("과거조회게스트");
    GuestSession other = signUp("다른조회게스트");
    insertTodo(session.guestId(), PAST_DATE, 30, "나중 순번");
    insertTodo(session.guestId(), PAST_DATE, 10, "같은 순번 첫 항목");
    insertTodo(session.guestId(), PAST_DATE, 10, "같은 순번 두 번째 항목");
    insertTodo(session.guestId(), SEOUL_TODAY, 1, "다른 날짜의 할 일");
    insertTodo(other.guestId(), PAST_DATE, 1, "다른 게스트의 할 일");

    mockMvc.perform(get(TODOS_URL).secure(true).cookie(session.cookie())
            .param("date", PAST_DATE.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.date").value(PAST_DATE.toString()))
        .andExpect(jsonPath("$.data.todos[*].title").value(contains(
            "같은 순번 첫 항목", "같은 순번 두 번째 항목", "나중 순번")));
  }

  @Test
  void returnsEmptyArrayWhenNoTodosMatch() throws Exception {
    GuestSession session = signUp("빈목록게스트");

    mockMvc.perform(get(TODOS_URL).secure(true).cookie(session.cookie())
            .param("date", PAST_DATE.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.date").value(PAST_DATE.toString()))
        .andExpect(jsonPath("$.data.todos").isArray())
        .andExpect(jsonPath("$.data.todos").isEmpty());
  }

  @Test
  void rejectsRequestsWithoutGuestCookie() throws Exception {
    mockMvc.perform(get(TODOS_URL).secure(true))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value(401))
        .andExpect(jsonPath("$.message").value(ErrorCode.UNAUTHORIZED.getMessage()));
  }

  @Test
  void replaysThirtiethCreationWithoutAddingAnotherRow() throws Exception {
    GuestSession session = signUp("재요청게스트");
    insertIncompleteTodos(session.guestId(), SEOUL_TODAY, 29);
    UUID createRequestId = UUID.randomUUID();

    MvcResult created = mockMvc.perform(createTodoRequest(session, createRequestId))
        .andExpect(status().isCreated())
        .andReturn();

    long storedTodoId = findStoredTodoId(session.guestId(), createRequestId);
    jsonPath("$.data.todoId").value(storedTodoId).match(created);
    assertThat(countTodos(session.guestId())).isEqualTo(30L);

    mockMvc.perform(createTodoRequest(session, createRequestId))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.data.todoId").value(storedTodoId));

    assertThat(countTodos(session.guestId())).isEqualTo(30L);
  }

  @Test
  void allowsOnlyOneConcurrentCreationWhenOneSlotRemains() throws Exception {
    GuestSession session = signUp("동시등록게스트");
    insertIncompleteTodos(session.guestId(), SEOUL_TODAY, 29);
    UUID firstRequestId = UUID.randomUUID();
    UUID secondRequestId = UUID.randomUUID();
    CyclicBarrier startTogether = new CyclicBarrier(2);

    // 서로 다른 키를 가진 두 요청이 출발점에 모인 뒤 같은 게스트로 등록을 시도한다.
    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      Future<MvcResult> first = executor.submit(
          () -> createAfterBarrier(session, firstRequestId, startTogether));
      Future<MvcResult> second = executor.submit(
          () -> createAfterBarrier(session, secondRequestId, startTogether));

      MvcResult firstResponse = first.get(5, SECONDS);
      MvcResult secondResponse = second.get(5, SECONDS);
      int firstStatus = firstResponse.getResponse().getStatus();
      int secondStatus = secondResponse.getResponse().getStatus();
      assertThat(new int[]{firstStatus, secondStatus}).containsExactlyInAnyOrder(201, 409);

      // 락 시간 초과도 409이므로, 실제 미완료 한도 초과인지 메시지를 확인한다.
      MvcResult conflict = firstStatus == HttpStatus.CONFLICT.value() ? firstResponse : secondResponse;
      jsonPath("$.message").value(ErrorCode.TODO_DAILY_LIMIT_EXCEEDED.getMessage()).match(conflict);
    }

    assertThat(countTodos(session.guestId())).isEqualTo(30L);
    Long newRows = jdbcTemplate.queryForObject("""
        select count(*) from todo where guest_id = ? and create_request_id in (?, ?)
        """, Long.class, session.guestId(), firstRequestId, secondRequestId);
    assertThat(newRows).isEqualTo(1L);
  }

  @Test
  void createsSeparateTodosForDifferentRequestIdsWithSameTitleAndDate() throws Exception {
    GuestSession session = signUp("중복제목게스트");
    UUID firstRequestId = UUID.randomUUID();
    UUID secondRequestId = UUID.randomUUID();

    MvcResult first = mockMvc.perform(createTodoRequest(session, firstRequestId))
        .andExpect(status().isCreated())
        .andReturn();
    MvcResult second = mockMvc.perform(createTodoRequest(session, secondRequestId))
        .andExpect(status().isCreated())
        .andReturn();

    long firstTodoId = findStoredTodoId(session.guestId(), firstRequestId);
    long secondTodoId = findStoredTodoId(session.guestId(), secondRequestId);
    jsonPath("$.data.todoId").value(firstTodoId).match(first);
    jsonPath("$.data.todoId").value(secondTodoId).match(second);
    assertThat(firstTodoId).isNotEqualTo(secondTodoId);

    StoredTodo firstTodo = findStoredTodo(firstTodoId);
    StoredTodo secondTodo = findStoredTodo(secondTodoId);
    assertThat(firstTodo.title()).isEqualTo("새 할 일");
    assertThat(secondTodo.title()).isEqualTo(firstTodo.title());
    assertThat(firstTodo.plannedDate()).isEqualTo(SEOUL_TODAY);
    assertThat(secondTodo.plannedDate()).isEqualTo(SEOUL_TODAY);
    assertThat(countTodos(session.guestId())).isEqualTo(2L);
  }

  @Test
  void defaultsCreationDateToTodayInSeoulWhenOmitted() throws Exception {
    GuestSession session = signUp("기본등록일게스트");
    UUID createRequestId = UUID.randomUUID();

    MvcResult created = mockMvc.perform(createTodoRequest(session, """
            {"createRequestId": "%s", "title": "기본 날짜 등록"}
            """.formatted(createRequestId)))
        .andExpect(status().isCreated())
        .andReturn();

    long todoId = findStoredTodoId(session.guestId(), createRequestId);
    jsonPath("$.data.todoId").value(todoId).match(created);
    assertThat(findStoredTodo(todoId).plannedDate()).isEqualTo(SEOUL_TODAY);
  }

  @Test
  void appliesCreationTitleLengthLimitAfterStrippingWhitespace() throws Exception {
    GuestSession session = signUp("제목길이게스트");
    UUID acceptedRequestId = UUID.randomUUID();
    String maxLengthTitle = "가".repeat(60);

    mockMvc.perform(createTodoRequest(session, """
            {"createRequestId": "%s", "title": "  %s  "}
            """.formatted(acceptedRequestId, maxLengthTitle)))
        .andExpect(status().isCreated());
    long todoId = findStoredTodoId(session.guestId(), acceptedRequestId);
    assertThat(findStoredTodo(todoId).title()).isEqualTo(maxLengthTitle);

    mockMvc.perform(createTodoRequest(session, """
            {"createRequestId": "%s", "title": "  %s  "}
            """.formatted(UUID.randomUUID(), "가".repeat(61))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("할 일 제목은 60자 이하여야 합니다."));

    assertThat(countTodos(session.guestId())).isEqualTo(1L);
  }

  @Test
  void storesReferenceStartTimeWithoutAnEndTime() throws Exception {
    GuestSession session = signUp("시작시각게스트");
    UUID createRequestId = UUID.randomUUID();
    LocalDate plannedDate = SEOUL_TODAY.plusDays(1);

    mockMvc.perform(createTodoRequest(session, """
            {"createRequestId": "%s", "title": "시작 시각만 등록",
             "plannedDate": "%s", "referenceStartTime": "09:30:00"}
            """.formatted(createRequestId, plannedDate)))
        .andExpect(status().isCreated());

    StoredTodo saved = findStoredTodo(findStoredTodoId(session.guestId(), createRequestId));
    assertThat(saved.plannedDate()).isEqualTo(plannedDate);
    assertThat(saved.referenceStartTime()).isEqualTo(LocalTime.of(9, 30));
    assertThat(saved.referenceEndTime()).isNull();
  }

  @Test
  void storesOvernightReferenceTimesAsOneTodoOnThePlannedDate() throws Exception {
    GuestSession session = signUp("익일시각게스트");
    UUID createRequestId = UUID.randomUUID();

    mockMvc.perform(createTodoRequest(session, """
            {"createRequestId": "%s", "title": "자정을 넘기는 계획", "plannedDate": "%s",
             "referenceStartTime": "23:00:00", "referenceEndTime": "01:00:00"}
            """.formatted(createRequestId, SEOUL_TODAY)))
        .andExpect(status().isCreated());

    long todoId = findStoredTodoId(session.guestId(), createRequestId);
    StoredTodo saved = findStoredTodo(todoId);
    assertThat(saved.plannedDate()).isEqualTo(SEOUL_TODAY);
    assertThat(saved.referenceStartTime()).isEqualTo(REFERENCE_START_TIME);
    assertThat(saved.referenceEndTime()).isEqualTo(REFERENCE_END_TIME);
    assertThat(countTodos(session.guestId())).isEqualTo(1L);

    mockMvc.perform(get(TODOS_URL).secure(true).cookie(session.cookie())
            .param("date", SEOUL_TODAY.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todos[0].todoId").value(todoId));
    mockMvc.perform(get(TODOS_URL).secure(true).cookie(session.cookie())
            .param("date", SEOUL_TODAY.plusDays(1).toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todos").isEmpty());
  }

  @Test
  void preservesReferenceTimesWhenOnlyTitleIsPatched() throws Exception {
    GuestSession session = signUp("제목수정게스트");
    long todoId = insertTodoWithReferenceTimes(session.guestId());

    mockMvc.perform(todoPatch(todoId, """
            {"title": "바뀐 제목"}
            """).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todoId").value(todoId))
        .andExpect(jsonPath("$.data.title").value("바뀐 제목"))
        .andExpect(jsonPath("$.data.referenceStartTime").value("23:00:00"))
        .andExpect(jsonPath("$.data.referenceEndTime").value("01:00:00"));

    StoredTodo saved = findStoredTodo(todoId);
    assertThat(saved.title()).isEqualTo("바뀐 제목");
    assertThat(saved.referenceStartTime()).isEqualTo(REFERENCE_START_TIME);
    assertThat(saved.referenceEndTime()).isEqualTo(REFERENCE_END_TIME);
  }

  @Test
  void preservesCompletionTimeWhenCompletedTodoTitleIsPatched() throws Exception {
    GuestSession session = signUp("완료제목수정게스트");
    long todoId = insertTodoWithReferenceTimes(session.guestId());
    Instant completedAt = NOW.minusSeconds(60);
    jdbcTemplate.update("update todo set completed_at = ? where id = ?",
        completedAt.atOffset(ZoneOffset.UTC), todoId);

    mockMvc.perform(todoPatch(todoId, """
            {"title": "완료 후 제목 수정"}
            """).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.title").value("완료 후 제목 수정"))
        .andExpect(jsonPath("$.data.completedAt").value(completedAt.toString()));

    assertThat(findCompletedAt(todoId)).isEqualTo(completedAt);
    assertThat(findStoredTodo(todoId).title()).isEqualTo("완료 후 제목 수정");
  }

  @Test
  void clearsReferenceTimesWhenPatchedWithExplicitNulls() throws Exception {
    GuestSession session = signUp("시간삭제게스트");
    long todoId = insertTodoWithReferenceTimes(session.guestId());

    mockMvc.perform(todoPatch(todoId, """
            {"referenceStartTime": null, "referenceEndTime": null}
            """).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.title").value(ORIGINAL_TITLE))
        .andExpect(jsonPath("$.data.referenceStartTime").value(nullValue()))
        .andExpect(jsonPath("$.data.referenceEndTime").value(nullValue()));

    StoredTodo saved = findStoredTodo(todoId);
    assertThat(saved.referenceStartTime()).isNull();
    assertThat(saved.referenceEndTime()).isNull();
  }

  @Test
  void rejectsBlankTitleInPatch() throws Exception {
    GuestSession session = signUp("공백수정게스트");
    long todoId = insertTodoWithReferenceTimes(session.guestId());

    mockMvc.perform(todoPatch(todoId, """
            {"title": "   "}
            """).cookie(session.cookie()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("할 일 제목은 1자 이상 60자 이하여야 합니다."));

    assertThat(findStoredTodo(todoId).title()).isEqualTo(ORIGINAL_TITLE);
  }

  @Test
  void rejectsPatchWithoutGuestCookie() throws Exception {
    mockMvc.perform(todoPatch(1L, """
            {"title": "바뀐 제목"}
            """))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value(401))
        .andExpect(jsonPath("$.message").value(ErrorCode.UNAUTHORIZED.getMessage()));
  }

  @Test
  void returnsNotFoundWhenTodoIsMissingFromGuestsList() throws Exception {
    GuestSession session = signUp("수정요청게스트");
    GuestSession owner = signUp("다른소유게스트");
    long todoId = insertTodoWithReferenceTimes(owner.guestId());
    String body = """
        {"title": "바뀐 제목"}
        """;

    mockMvc.perform(todoPatch(todoId, body).cookie(session.cookie()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value(ErrorCode.TODO_NOT_FOUND.getMessage()));
    mockMvc.perform(todoPatch(Long.MAX_VALUE, body).cookie(session.cookie()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value(ErrorCode.TODO_NOT_FOUND.getMessage()));

    assertThat(findStoredTodo(todoId).title()).isEqualTo(ORIGINAL_TITLE);
  }

  @Test
  void savesOnlyOnePatchWhenConcurrentRequestsReadTheSameVersion() throws Exception {
    GuestSession session = signUp("동시수정게스트");
    long todoId = insertTodoWithReferenceTimes(session.guestId());
    String firstTitle = "첫 번째 수정";
    String secondTitle = "두 번째 수정";
    int originalVersion = findStoredTodo(todoId).version();

    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      List<Future<MvcResult>> requests = transactionTemplate.execute(transaction -> {
        // 잠금을 유지해 두 요청이 같은 버전을 읽고 각각 UPDATE를 대기하도록 한다.
        int lockOwner = lockTodoRow(todoId);
        Future<MvcResult> first = executor.submit(() -> mockMvc.perform(todoPatch(todoId, """
            {"title": "%s"}
            """.formatted(firstTitle)).cookie(session.cookie())).andReturn());
        Future<MvcResult> second = executor.submit(() -> mockMvc.perform(todoPatch(todoId, """
            {"title": "%s"}
            """.formatted(secondTitle)).cookie(session.cookie())).andReturn());

        await("두 PATCH 요청의 UPDATE 대기").pollInSameThread()
            .pollInterval(Duration.ofMillis(20)).atMost(5, SECONDS)
            .until(() -> countBlockedTodoUpdates(lockOwner) == 2L);
        return List.of(first, second);
      });

      MvcResult firstResponse = requests.get(0).get(5, SECONDS);
      MvcResult secondResponse = requests.get(1).get(5, SECONDS);
      int firstStatus = firstResponse.getResponse().getStatus();
      int secondStatus = secondResponse.getResponse().getStatus();
      assertThat(new int[]{firstStatus, secondStatus}).containsExactlyInAnyOrder(200, 409);

      boolean firstSaved = firstStatus == HttpStatus.OK.value();
      MvcResult success = firstSaved ? firstResponse : secondResponse;
      MvcResult conflict = firstSaved ? secondResponse : firstResponse;
      String savedTitle = firstSaved ? firstTitle : secondTitle;
      jsonPath("$.data.title").value(savedTitle).match(success);
      jsonPath("$.message").value(ErrorCode.TODO_DETAILS_CONFLICT.getMessage()).match(conflict);

      StoredTodo saved = findStoredTodo(todoId);
      assertThat(saved.title()).isEqualTo(savedTitle);
      assertThat(saved.version()).isEqualTo(originalVersion + 1);
    }
  }

  @ParameterizedTest
  @ValueSource(ints = {0, 1})
  void movesIncompleteTodoToTodayOrFuture(int daysFromToday) throws Exception {
    GuestSession session = signUp("계획이동" + daysFromToday);
    LocalDate targetDate = SEOUL_TODAY.plusDays(daysFromToday);
    long todoId = insertTodoWithReferenceTimes(session.guestId(), PAST_DATE);
    insertIncompleteTodos(session.guestId(), targetDate, 29);
    long completedTodo = insertTodoWithReferenceTimes(session.guestId(), targetDate);
    jdbcTemplate.update("update todo set completed_at = current_timestamp, sort_order = 30 where id = ?",
        completedTodo);

    mockMvc.perform(moveTodoRequest(todoId, targetDate).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todoId").value(todoId))
        .andExpect(jsonPath("$.data.plannedDate").value(targetDate.toString()));

    StoredTodo moved = findStoredTodo(todoId);
    assertThat(moved.plannedDate()).isEqualTo(targetDate);
    assertThat(moved.sortOrder()).isEqualTo(31);
    assertThat(moved.title()).isEqualTo(ORIGINAL_TITLE);
    assertThat(moved.referenceStartTime()).isEqualTo(REFERENCE_START_TIME);
    assertThat(moved.referenceEndTime()).isEqualTo(REFERENCE_END_TIME);
    assertThat(countIncompleteTodos(session.guestId(), targetDate)).isEqualTo(30L);
    assertThat(countTodos(session.guestId())).isEqualTo(31L);
  }

  @Test
  void rejectsMoveToPastDateInSeoul() throws Exception {
    GuestSession session = signUp("과거이동게스트");
    long todoId = insertTodoWithReferenceTimes(session.guestId());

    mockMvc.perform(moveTodoRequest(todoId, PAST_DATE).cookie(session.cookie()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value(ErrorCode.INVALID_REQUEST.getMessage()));

    assertThat(findStoredTodo(todoId).plannedDate()).isEqualTo(SEOUL_TODAY);
  }

  @Test
  void rejectsMoveOfCompletedTodo() throws Exception {
    GuestSession session = signUp("완료이동게스트");
    long todoId = insertTodoWithReferenceTimes(session.guestId());
    jdbcTemplate.update("update todo set completed_at = current_timestamp where id = ?", todoId);

    mockMvc.perform(moveTodoRequest(todoId, SEOUL_TODAY.plusDays(1)).cookie(session.cookie()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.TODO_COMPLETED_MOVE_NOT_ALLOWED.getMessage()));

    assertThat(findStoredTodo(todoId).plannedDate()).isEqualTo(SEOUL_TODAY);
  }

  @Test
  void rejectsMoveWhenTargetDateAlreadyHasThirtyIncompleteTodos() throws Exception {
    GuestSession session = signUp("한도이동게스트");
    long todoId = insertTodoWithReferenceTimes(session.guestId(), PAST_DATE);
    insertIncompleteTodos(session.guestId(), SEOUL_TODAY, 30);

    mockMvc.perform(moveTodoRequest(todoId, SEOUL_TODAY).cookie(session.cookie()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.TODO_DAILY_LIMIT_EXCEEDED.getMessage()));

    assertThat(findStoredTodo(todoId).plannedDate()).isEqualTo(PAST_DATE);
    assertThat(countIncompleteTodos(session.guestId(), SEOUL_TODAY)).isEqualTo(30L);
  }

  @Test
  void returnsCurrentDateForRepeatedMoveToSameFullDate() throws Exception {
    GuestSession session = signUp("같은날이동게스트");
    long todoId = insertTodoWithReferenceTimes(session.guestId());
    insertIncompleteTodos(session.guestId(), SEOUL_TODAY, 29);
    StoredTodo before = findStoredTodo(todoId);

    mockMvc.perform(moveTodoRequest(todoId, SEOUL_TODAY).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.plannedDate").value(SEOUL_TODAY.toString()));

    assertThat(findStoredTodo(todoId)).isEqualTo(before);
  }

  @Test
  void requiresAuthenticationAndOwnershipForMove() throws Exception {
    GuestSession owner = signUp("이동항목소유자");
    GuestSession other = signUp("이동요청게스트");
    long todoId = insertTodoWithReferenceTimes(owner.guestId(), PAST_DATE);

    mockMvc.perform(moveTodoRequest(todoId, SEOUL_TODAY))
        .andExpect(status().isUnauthorized());
    mockMvc.perform(moveTodoRequest(todoId, SEOUL_TODAY).cookie(other.cookie()))
        .andExpect(status().isNotFound());

    assertThat(findStoredTodo(todoId).plannedDate()).isEqualTo(PAST_DATE);
  }

  @Test
  void allowsOnlyOneMoveOrCreationWhenOneSlotRemains() throws Exception {
    GuestSession session = signUp("등록이동경합");
    long todoId = insertTodoWithReferenceTimes(session.guestId(), PAST_DATE);
    insertIncompleteTodos(session.guestId(), SEOUL_TODAY, 29);
    UUID createRequestId = UUID.randomUUID();
    AtomicReference<Thread> registrationThread = new AtomicReference<>();

    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      List<Future<MvcResult>> requests = transactionTemplate.execute(transaction -> {
        int lockOwner = lockTodoRow(todoId);
        Future<MvcResult> move = executor.submit(() -> mockMvc.perform(
            moveTodoRequest(todoId, SEOUL_TODAY).cookie(session.cookie())).andReturn());
        await("날짜 이동 요청의 UPDATE 대기").pollInSameThread().atMost(5, SECONDS)
            .until(() -> countBlockedTodoUpdates(lockOwner) == 1L);

        Future<MvcResult> create = executor.submit(() -> {
          registrationThread.set(Thread.currentThread());
          return mockMvc.perform(createTodoRequest(session, createRequestId)).andReturn();
        });
        // 등록이 게스트 락을 기다리는 동안 이동 요청은 아직 커밋을 기다린다.
        await("등록 요청의 게스트 락 대기").pollInSameThread()
            .pollInterval(Duration.ofMillis(10)).atMost(5, SECONDS)
            .until(() -> isWaitingForGuestLock(registrationThread.get()));
        return List.of(move, create);
      });

      status().isOk().match(requests.get(0).get(5, SECONDS));
      MvcResult conflict = requests.get(1).get(5, SECONDS);
      status().isConflict().match(conflict);
      jsonPath("$.message").value(ErrorCode.TODO_DAILY_LIMIT_EXCEEDED.getMessage()).match(conflict);
    }

    assertThat(findStoredTodo(todoId).plannedDate()).isEqualTo(SEOUL_TODAY);
    assertThat(countIncompleteTodos(session.guestId(), SEOUL_TODAY)).isEqualTo(30L);
    assertThat(countTodos(session.guestId())).isEqualTo(30L);
  }

  @Test
  void rejectsCreationIfGuestLockWaitTimesOutWithoutSaving() throws Exception {
    GuestSession session = signUp("락대기초과게스트");
    UUID createRequestId = UUID.randomUUID();

    try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
      Future<MvcResult> timedOutRequest = todoWriteExecutor.execute(session.guestId(), () -> {
        long lockedAt = System.nanoTime();
        Future<MvcResult> request = executor.submit(
            () -> mockMvc.perform(createTodoRequest(session, createRequestId)).andReturn());

        // 후속 요청의 응답이 돌아올 때까지 락을 풀지 않는다.
        await("게스트 락 대기 시간 초과 응답").pollInSameThread().atMost(5, SECONDS)
            .until(request::isDone);
        assertThat(Duration.ofNanos(System.nanoTime() - lockedAt))
            .isGreaterThanOrEqualTo(Duration.ofSeconds(1));
        return request;
      });

      MvcResult conflict = timedOutRequest.get(5, SECONDS);
      status().isConflict().match(conflict);
      jsonPath("$.code").value(409).match(conflict);
      jsonPath("$.message").value(ErrorCode.TODO_LOCK_TIMEOUT.getMessage()).match(conflict);
    }

    // 락이 해제된 뒤에도 시간 초과된 등록은 반영되지 않는다.
    assertThat(countTodos(session.guestId())).isZero();
  }

  @Test
  void rejectsOrderPatchWithoutGuestCookie() throws Exception {
    mockMvc.perform(orderTodoRequest("""
            {"plannedDate": "%s", "todoIds": []}
            """.formatted(SEOUL_TODAY)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.message").value(ErrorCode.UNAUTHORIZED.getMessage()));
  }

  @Test
  void rejectsOrderPatchWithoutPlannedDate() throws Exception {
    GuestSession session = signUp("날짜없는정렬");

    mockMvc.perform(orderTodoRequest("""
            {"todoIds": []}
            """).cookie(session.cookie()))
        .andExpect(status().isBadRequest());
  }

  @Test
  void showsCurrentTodoAcrossDatesAndRestoresPreviousTodosToTheirOriginalSlots() throws Exception {
    GuestSession session = signUp("현재할일변경");
    insertTodo(session.guestId(), PAST_DATE, 1, "과거 첫 할 일");
    long pastTodo = insertTodoAndGetId(session.guestId(), PAST_DATE, 2, "과거 선택 항목");
    insertTodo(session.guestId(), PAST_DATE, 3, "과거 마지막 할 일");
    insertTodo(session.guestId(), SEOUL_TODAY, 1, "오늘 첫 할 일");
    long todayTodo = insertTodoAndGetId(session.guestId(), SEOUL_TODAY, 4, "오늘 선택 항목");
    insertTodo(session.guestId(), SEOUL_TODAY, 5, "오늘 마지막 할 일");
    StoredTodo originalPastTodo = findStoredTodo(pastTodo);
    StoredTodo originalTodayTodo = findStoredTodo(todayTodo);

    mockMvc.perform(selectCurrentTodoRequest(pastTodo).cookie(session.cookie()))
        .andExpect(status().isNoContent())
        .andExpect(content().string(""));

    mockMvc.perform(todosForDate(session, SEOUL_TODAY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.currentTodo.todoId").value(pastTodo))
        .andExpect(jsonPath("$.data.todos[*].title")
            .value(contains("오늘 첫 할 일", "오늘 선택 항목", "오늘 마지막 할 일")));
    mockMvc.perform(todosForDate(session, PAST_DATE))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.currentTodo.todoId").value(pastTodo))
        .andExpect(jsonPath("$.data.todos[*].title").value(contains("과거 첫 할 일", "과거 마지막 할 일")));

    mockMvc.perform(selectCurrentTodoRequest(todayTodo).cookie(session.cookie()))
        .andExpect(status().isNoContent());

    mockMvc.perform(todosForDate(session, PAST_DATE))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.currentTodo.todoId").value(todayTodo))
        .andExpect(jsonPath("$.data.todos[*].title")
            .value(contains("과거 첫 할 일", "과거 선택 항목", "과거 마지막 할 일")))
        .andExpect(jsonPath("$.data.todos[1].sortOrder").value(2));
    mockMvc.perform(todosForDate(session, SEOUL_TODAY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.currentTodo.todoId").value(todayTodo))
        .andExpect(jsonPath("$.data.todos[*].title").value(contains("오늘 첫 할 일", "오늘 마지막 할 일")));

    mockMvc.perform(delete(CURRENT_TODO_URL).secure(true).cookie(session.cookie()))
        .andExpect(status().isNoContent())
        .andExpect(content().string(""));

    mockMvc.perform(todosForDate(session, SEOUL_TODAY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.currentTodo").hasJsonPath())
        .andExpect(jsonPath("$.data.currentTodo").value(nullValue()))
        .andExpect(jsonPath("$.data.todos[*].title")
            .value(contains("오늘 첫 할 일", "오늘 선택 항목", "오늘 마지막 할 일")))
        .andExpect(jsonPath("$.data.todos[1].sortOrder").value(4));
    assertThat(findStoredTodo(pastTodo)).isEqualTo(originalPastTodo);
    assertThat(findStoredTodo(todayTodo)).isEqualTo(originalTodayTodo);
  }

  @Test
  void rejectsOtherGuestsAndCompletedTodosWithoutReplacingCurrentSelection() throws Exception {
    GuestSession session = signUp("현재할일소유자");
    GuestSession other = signUp("현재할일타인");
    long currentTodo = insertTodoAndGetId(session.guestId(), SEOUL_TODAY, 1, "선택 가능한 할 일");
    long completedTodo = insertTodoAndGetId(session.guestId(), SEOUL_TODAY, 2, "완료한 할 일");
    long otherTodo = insertTodoAndGetId(other.guestId(), SEOUL_TODAY, 1, "다른 게스트의 할 일");
    jdbcTemplate.update("update todo set completed_at = current_timestamp where id = ?", completedTodo);

    mockMvc.perform(selectCurrentTodoRequest(currentTodo).cookie(session.cookie()))
        .andExpect(status().isNoContent());

    mockMvc.perform(selectCurrentTodoRequest(otherTodo).cookie(session.cookie()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value(ErrorCode.TODO_NOT_FOUND.getMessage()));
    mockMvc.perform(todosForDate(session, SEOUL_TODAY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.currentTodo.todoId").value(currentTodo));

    mockMvc.perform(selectCurrentTodoRequest(completedTodo).cookie(session.cookie()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.TODO_COMPLETED_SELECT_NOT_ALLOWED.getMessage()));
    mockMvc.perform(todosForDate(session, SEOUL_TODAY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.currentTodo.todoId").value(currentTodo));
  }

  @Test
  void requiresGuestCookieToSelectOrClearCurrentTodo() throws Exception {
    mockMvc.perform(selectCurrentTodoRequest(1L))
        .andExpect(status().isUnauthorized());
    mockMvc.perform(delete(CURRENT_TODO_URL).secure(true))
        .andExpect(status().isUnauthorized());
  }

  @ParameterizedTest
  @EnumSource(value = TimerState.Status.class, names = {"RUNNING", "PAUSED"})
  void currentTodoChangesPreserveTimerStateAndRemainingTime(TimerState.Status timerStatus)
      throws Exception {
    GuestSession session = signUp("슬롯타이머" + timerStatus.name());
    long firstTodo = insertTodoWithReferenceTimes(session.guestId(), PAST_DATE);
    long secondTodo = insertTodoWithReferenceTimes(session.guestId());
    long durationMs = 25 * 60_000L;
    long remainingMs = 17 * 60_000L + 24_000L;
    boolean running = timerStatus == TimerState.Status.RUNNING;
    Instant endsAt = running ? NOW.plusMillis(remainingMs) : null;
    // 실행 중인 구간은 고정 시각까지 정산된 상태로 시작한다.
    TimerState timer = new TimerState(UUID.randomUUID(), TimerState.Phase.FOCUS, timerStatus,
        durationMs, running ? endsAt.minusMillis(durationMs) : null, endsAt,
        running ? null : remainingMs, new TimerDurations(1500, 300, 900), 0, running ? NOW : null);
    timerStore.update(session.guestId(), current -> timer);

    MvcResult before = mockMvc.perform(get(TIMER_URL).secure(true).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value(timerStatus.name()))
        .andExpect(jsonPath("$.data.intervalId").value(timer.intervalId().toString()))
        .andReturn();
    if (running) {
      jsonPath("$.data.endsAt").value(endsAt.toString()).match(before);
      jsonPath("$.data.serverNow").value(NOW.toString()).match(before);
    } else {
      jsonPath("$.data.remainingMs").value(remainingMs).match(before);
    }
    String originalResponse = before.getResponse().getContentAsString();

    mockMvc.perform(selectCurrentTodoRequest(firstTodo).cookie(session.cookie()))
        .andExpect(status().isNoContent());
    assertTimerUnchanged(session, timer, originalResponse);

    mockMvc.perform(selectCurrentTodoRequest(secondTodo).cookie(session.cookie()))
        .andExpect(status().isNoContent());
    assertTimerUnchanged(session, timer, originalResponse);

    mockMvc.perform(delete(CURRENT_TODO_URL).secure(true).cookie(session.cookie()))
        .andExpect(status().isNoContent());
    assertTimerUnchanged(session, timer, originalResponse);
  }

  @Test
  void repeatedCompletionKeepsFirstStoredTimestamp() throws Exception {
    GuestSession session = signUp("완료재요청게스트");
    long todoId = insertTodoWithReferenceTimes(session.guestId(), PAST_DATE);
    Instant completedAt = NOW.plusNanos(123_456_000L);
    doReturn(completedAt.plusNanos(789L)).when(todoQueryClock).instant();

    mockMvc.perform(completeTodoRequest(todoId).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todoId").value(todoId))
        .andExpect(jsonPath("$.data.title").value(ORIGINAL_TITLE))
        .andExpect(jsonPath("$.data.completedAt").value(completedAt.toString()));
    assertThat(findCompletedAt(todoId)).isEqualTo(completedAt);

    // 서버 시각이 지난 뒤 재요청해도 첫 응답과 저장된 완료 시각이 유지된다.
    doReturn(completedAt.plusSeconds(60)).when(todoQueryClock).instant();

    mockMvc.perform(completeTodoRequest(todoId).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.completedAt").value(completedAt.toString()));
    assertThat(findCompletedAt(todoId)).isEqualTo(completedAt);
  }

  @Test
  void requiresAuthenticationAndOwnershipForCompletion() throws Exception {
    GuestSession owner = signUp("완료항목소유자");
    GuestSession other = signUp("완료요청게스트");
    long todoId = insertTodoWithReferenceTimes(owner.guestId());

    mockMvc.perform(completeTodoRequest(todoId))
        .andExpect(status().isUnauthorized());
    mockMvc.perform(completeTodoRequest(todoId).cookie(other.cookie()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value(ErrorCode.TODO_NOT_FOUND.getMessage()));
    assertThat(findCompletedAt(todoId)).isNull();
  }

  @Test
  void completesCurrentTodoAndPreservesRunningTimerAndFocusTotals() throws Exception {
    GuestSession session = signUp("현재할일완료");
    long todoId = insertTodoWithReferenceTimes(session.guestId());
    mockMvc.perform(selectCurrentTodoRequest(todoId).cookie(session.cookie()))
        .andExpect(status().isNoContent());
    assertThat(findCurrentTodoId(session.guestId())).isEqualTo(todoId);

    performAndVerifyFocusUnchanged(session,
        () -> mockMvc.perform(completeTodoRequest(todoId).cookie(session.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.completedAt").value(NOW.toString()))
            .andReturn());

    assertThat(findCompletedAt(todoId)).isEqualTo(NOW);
    assertThat(findCurrentTodoId(session.guestId())).isNull();
  }

  @Test
  void clearsCurrentSlotWhenSelectionCommitsBeforeCompletion() throws Exception {
    GuestSession session = signUp("선택먼저완료");
    long todoId = insertTodoWithReferenceTimes(session.guestId());

    List<MvcResult> responses = performAndVerifyFocusUnchanged(session,
        () -> performOverlappingChanges(
            () -> lockGuestRow(session.guestId()), "guest",
            selectCurrentTodoRequest(todoId).cookie(session.cookie()),
            completeTodoRequest(todoId).cookie(session.cookie())));

    status().isNoContent().match(responses.getFirst());
    status().isOk().match(responses.getLast());
    assertThat(findCompletedAt(todoId)).isEqualTo(NOW);
    assertThat(findCurrentTodoId(session.guestId())).isNull();
  }

  @Test
  void rejectsSelectionWhenCompletionCommitsFirst() throws Exception {
    GuestSession session = signUp("완료먼저선택");
    long todoId = insertTodoWithReferenceTimes(session.guestId());

    List<MvcResult> responses = performAndVerifyFocusUnchanged(session,
        () -> performOverlappingChanges(
            () -> lockTodoRow(todoId), "todo",
            completeTodoRequest(todoId).cookie(session.cookie()),
            selectCurrentTodoRequest(todoId).cookie(session.cookie())));

    status().isOk().match(responses.getFirst());
    MvcResult rejectedSelection = responses.getLast();
    status().isConflict().match(rejectedSelection);
    jsonPath("$.message").value(ErrorCode.TODO_COMPLETED_SELECT_NOT_ALLOWED.getMessage())
        .match(rejectedSelection);
    assertThat(findCompletedAt(todoId)).isEqualTo(NOW);
    assertThat(findCurrentTodoId(session.guestId())).isNull();
  }

  @Test
  void clearsCompletedAtAndUsesNewTimestampOnRecompletion() throws Exception {
    GuestSession session = signUp("완료취소게스트");
    long todoId = insertTodoWithReferenceTimes(session.guestId(), PAST_DATE);

    mockMvc.perform(completeTodoRequest(todoId).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.completedAt").value(NOW.toString()));

    mockMvc.perform(cancelCompletionRequest(todoId).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todoId").value(todoId))
        .andExpect(jsonPath("$.data.completedAt").hasJsonPath())
        .andExpect(jsonPath("$.data.completedAt").value(nullValue()));
    assertThat(findCompletedAt(todoId)).isNull();

    Instant recompletedAt = NOW.plusSeconds(60);
    doReturn(recompletedAt).when(todoQueryClock).instant();

    mockMvc.perform(completeTodoRequest(todoId).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.completedAt").value(recompletedAt.toString()));
    assertThat(findCompletedAt(todoId)).isEqualTo(recompletedAt);
  }

  @Test
  void countsCurrentTodoTowardTheDailyCreationLimit() throws Exception {
    GuestSession session = signUp("현재슬롯등록한도");
    insertIncompleteTodos(session.guestId(), SEOUL_TODAY, 29);
    long selectedTodoId = insertTodoAndGetId(session.guestId(), SEOUL_TODAY, 30, "현재 할 일");

    mockMvc.perform(selectCurrentTodoRequest(selectedTodoId).cookie(session.cookie()))
        .andExpect(status().isNoContent());
    mockMvc.perform(todosForDate(session, SEOUL_TODAY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.currentTodo.todoId").value(selectedTodoId))
        .andExpect(jsonPath("$.data.todos.length()").value(29));

    mockMvc.perform(createTodoRequest(session, UUID.randomUUID()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.TODO_DAILY_LIMIT_EXCEEDED.getMessage()));

    assertThat(countTodos(session.guestId())).isEqualTo(30L);
    assertThat(countIncompleteTodos(session.guestId(), SEOUL_TODAY)).isEqualTo(30L);
    assertThat(findCurrentTodoId(session.guestId())).isEqualTo(selectedTodoId);
  }

  @Test
  void permitsCancellationAboveDailyLimitAndStillRejectsNewTodo() throws Exception {
    GuestSession session = signUp("한도초과취소");
    insertIncompleteTodos(session.guestId(), SEOUL_TODAY, 30);
    long todoId = insertTodoAndGetId(session.guestId(), SEOUL_TODAY, 31, "완료 취소할 일");

    mockMvc.perform(completeTodoRequest(todoId).cookie(session.cookie()))
        .andExpect(status().isOk());
    assertThat(countIncompleteTodos(session.guestId(), SEOUL_TODAY)).isEqualTo(30L);

    mockMvc.perform(cancelCompletionRequest(todoId).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.completedAt").value(nullValue()));
    assertThat(findCompletedAt(todoId)).isNull();
    assertThat(countIncompleteTodos(session.guestId(), SEOUL_TODAY)).isEqualTo(31L);

    mockMvc.perform(createTodoRequest(session, UUID.randomUUID()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.TODO_DAILY_LIMIT_EXCEEDED.getMessage()));
    assertThat(countTodos(session.guestId())).isEqualTo(31L);
    assertThat(countIncompleteTodos(session.guestId(), SEOUL_TODAY)).isEqualTo(31L);
  }

  @Test
  void requiresAuthenticationAndOwnershipToCancelCompletion() throws Exception {
    GuestSession owner = signUp("취소항목소유자");
    GuestSession other = signUp("취소요청게스트");
    long todoId = insertTodoWithReferenceTimes(owner.guestId());
    mockMvc.perform(completeTodoRequest(todoId).cookie(owner.cookie()))
        .andExpect(status().isOk());

    mockMvc.perform(cancelCompletionRequest(todoId))
        .andExpect(status().isUnauthorized());
    mockMvc.perform(cancelCompletionRequest(todoId).cookie(other.cookie()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value(ErrorCode.TODO_NOT_FOUND.getMessage()));
    assertThat(findCompletedAt(todoId)).isEqualTo(NOW);
  }

  @Test
  void deletesCurrentTodoAndPreservesRunningTimerAndFocusTotals() throws Exception {
    GuestSession session = signUp("현재할일삭제");
    long todoId = insertTodoWithReferenceTimes(session.guestId());
    mockMvc.perform(selectCurrentTodoRequest(todoId).cookie(session.cookie()))
        .andExpect(status().isNoContent());
    assertThat(findCurrentTodoId(session.guestId())).isEqualTo(todoId);

    performAndVerifyFocusUnchanged(session,
        () -> mockMvc.perform(deleteTodoRequest(todoId).cookie(session.cookie()))
            .andExpect(status().isNoContent())
            .andExpect(content().string(""))
            .andReturn());

    assertThat(countTodos(session.guestId())).isZero();
    assertThat(findCurrentTodoId(session.guestId())).isNull();
    mockMvc.perform(todosForDate(session, SEOUL_TODAY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.currentTodo").hasJsonPath())
        .andExpect(jsonPath("$.data.currentTodo").value(nullValue()))
        .andExpect(jsonPath("$.data.todos").isEmpty());
  }

  @Test
  void requiresAuthenticationAndOwnershipToDeleteTodo() throws Exception {
    GuestSession owner = signUp("삭제항목소유자");
    GuestSession other = signUp("삭제요청게스트");
    long todoId = insertTodoWithReferenceTimes(owner.guestId());
    mockMvc.perform(selectCurrentTodoRequest(todoId).cookie(owner.cookie()))
        .andExpect(status().isNoContent());

    mockMvc.perform(deleteTodoRequest(todoId))
        .andExpect(status().isUnauthorized());
    mockMvc.perform(deleteTodoRequest(todoId).cookie(other.cookie()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value(ErrorCode.TODO_NOT_FOUND.getMessage()));

    assertThat(countTodos(owner.guestId())).isEqualTo(1L);
    assertThat(findCurrentTodoId(owner.guestId())).isEqualTo(todoId);
  }

  @Test
  void findsOnlyOwnCompletionsWithinTheSelectedSeoulDate() throws Exception {
    GuestSession session = signUp("완료기록경계");
    GuestSession other = signUp("다른완료기록");
    Instant midnight = Instant.parse("2026-12-02T15:00:00Z");
    Instant nextMidnight = Instant.parse("2026-12-03T15:00:00Z");
    long plannedYesterday = insertTodoAndGetId(session.guestId(), PAST_DATE, 1, "자정에 완료");
    doReturn(midnight).when(todoQueryClock).instant();
    mockMvc.perform(completeTodoRequest(plannedYesterday).cookie(session.cookie()))
        .andExpect(status().isOk());

    // 완료 시각이 날짜 경계의 어느 쪽에 있는지 확인할 수 있도록 행을 배치한다.
    insertCompletedTodo(session.guestId(), SEOUL_TODAY, 1, "조회일 자정 직전",
        midnight.minusNanos(1_000));
    insertCompletedTodo(session.guestId(), SEOUL_TODAY, 2, "다음 날 자정 직전",
        nextMidnight.minusNanos(1_000));
    insertCompletedTodo(session.guestId(), SEOUL_TODAY, 3, "다음 날 자정", nextMidnight);
    insertCompletedTodo(other.guestId(), SEOUL_TODAY, 1, "다른 게스트의 기록", midnight);
    insertTodo(session.guestId(), SEOUL_TODAY, 4, "미완료 할 일");

    mockMvc.perform(todosForDate(session, PAST_DATE))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.date").value(PAST_DATE.toString()))
        .andExpect(jsonPath("$.data.todos[0].todoId").value(plannedYesterday))
        .andExpect(jsonPath("$.data.todos[0].completedAt").value(midnight.toString()));

    mockMvc.perform(completionRecordsRequest(SEOUL_TODAY).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.date").value(SEOUL_TODAY.toString()))
        .andExpect(jsonPath("$.data.records[*].title").value(contains("다음 날 자정 직전", "자정에 완료")))
        .andExpect(jsonPath("$.data.records[1].todoId").value(plannedYesterday))
        .andExpect(jsonPath("$.data.records[1].completedAt").value(midnight.toString()));

    mockMvc.perform(completionRecordsRequest(PAST_DATE).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.records[*].title").value(contains("조회일 자정 직전")));
    mockMvc.perform(completionRecordsRequest(SEOUL_TODAY.plusDays(1)).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.records[*].title").value(contains("다음 날 자정")));
  }

  @Test
  void alternatingTodoAndCompletionQueriesPreservesCurrentSelectionAndRunningTimer() throws Exception {
    GuestSession session = signUp("공책탭전환");
    long completedTodoId = insertTodoWithReferenceTimes(session.guestId(), PAST_DATE);
    long currentTodoId = insertTodoAndGetId(session.guestId(), SEOUL_TODAY, 1, "현재 할 일");
    mockMvc.perform(completeTodoRequest(completedTodoId).cookie(session.cookie()))
        .andExpect(status().isOk());
    mockMvc.perform(selectCurrentTodoRequest(currentTodoId).cookie(session.cookie()))
        .andExpect(status().isNoContent());
    assertThat(findCurrentTodoId(session.guestId())).isEqualTo(currentTodoId);

    TimerDurations durations = new TimerDurations(1500, 300, 900);
    long durationMs = durations.durationMs(TimerState.Phase.FOCUS);
    Instant startedAt = NOW.minusSeconds(45);
    TimerState running = new TimerState(UUID.randomUUID(), TimerState.Phase.FOCUS,
        TimerState.Status.RUNNING, durationMs, startedAt, startedAt.plusMillis(durationMs),
        null, durations, 0, NOW);
    timerStore.update(session.guestId(), current -> running);
    String timerBefore = mockMvc.perform(get(TIMER_URL).secure(true).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("RUNNING"))
        .andExpect(jsonPath("$.data.endsAt").value(running.endsAt().toString()))
        .andExpect(jsonPath("$.data.serverNow").value(NOW.toString()))
        .andReturn().getResponse().getContentAsString();

    mockMvc.perform(todosForDate(session, PAST_DATE))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.currentTodo.todoId").value(currentTodoId))
        .andExpect(jsonPath("$.data.todos[0].todoId").value(completedTodoId));
    assertThat(findCurrentTodoId(session.guestId())).isEqualTo(currentTodoId);
    assertTimerUnchanged(session, running, timerBefore);

    assertCompletionRecord(session, completedTodoId, ORIGINAL_TITLE, NOW);
    assertThat(findCurrentTodoId(session.guestId())).isEqualTo(currentTodoId);
    assertTimerUnchanged(session, running, timerBefore);

    mockMvc.perform(todosForDate(session, SEOUL_TODAY))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.currentTodo.todoId").value(currentTodoId));
    assertThat(findCurrentTodoId(session.guestId())).isEqualTo(currentTodoId);
    assertTimerUnchanged(session, running, timerBefore);
  }

  @Test
  void completionRecordsReflectRenamingCancellationRecompletionAndDeletion() throws Exception {
    GuestSession session = signUp("완료기록변경");
    long todoId = insertTodoWithReferenceTimes(session.guestId(), PAST_DATE);
    mockMvc.perform(completeTodoRequest(todoId).cookie(session.cookie()))
        .andExpect(status().isOk());
    assertCompletionRecord(session, todoId, ORIGINAL_TITLE, NOW);

    String updatedTitle = "완료 후 바꾼 제목";
    mockMvc.perform(todoPatch(todoId, """
            {"title": "%s"}
            """.formatted(updatedTitle)).cookie(session.cookie()))
        .andExpect(status().isOk());
    assertCompletionRecord(session, todoId, updatedTitle, NOW);

    mockMvc.perform(cancelCompletionRequest(todoId).cookie(session.cookie()))
        .andExpect(status().isOk());
    assertNoCompletionRecords(session);

    Instant recompletedAt = NOW.plusSeconds(60);
    doReturn(recompletedAt).when(todoQueryClock).instant();
    mockMvc.perform(completeTodoRequest(todoId).cookie(session.cookie()))
        .andExpect(status().isOk());
    assertCompletionRecord(session, todoId, updatedTitle, recompletedAt);

    mockMvc.perform(deleteTodoRequest(todoId).cookie(session.cookie()))
        .andExpect(status().isNoContent());
    assertNoCompletionRecords(session);
  }

  @Test
  void completionRecordsRequireCookieAndDateAndReturnEmptyArrayForNoRecords() throws Exception {
    mockMvc.perform(completionRecordsRequest(SEOUL_TODAY))
        .andExpect(status().isUnauthorized());
    mockMvc.perform(head(COMPLETION_RECORDS_URL).secure(true).param("date", SEOUL_TODAY.toString()))
        .andExpect(status().isUnauthorized());

    GuestSession session = signUp("빈완료기록");
    mockMvc.perform(get(COMPLETION_RECORDS_URL).secure(true).cookie(session.cookie()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value(ErrorCode.INVALID_REQUEST.getMessage()));
    assertNoCompletionRecords(session);
  }

  // 일괄 순서 갱신과 행 버전의 트랜잭션 ID는 테스트용 PostgreSQL에서 검증한다.
  @Nested
  @EnabledIfEnvironmentVariable(named = "TODO_ORDER_POSTGRES_URL", matches = "jdbc:postgresql:.+")
  @TestPropertySource(properties = {
      "spring.datasource.url=${TODO_ORDER_POSTGRES_URL}",
      "spring.datasource.driver-class-name=org.postgresql.Driver",
      "spring.datasource.username=${TODO_ORDER_POSTGRES_USER:postgres}",
      "spring.datasource.password=${TODO_ORDER_POSTGRES_PASSWORD:}",
      "spring.jpa.hibernate.ddl-auto=validate",
      "spring.flyway.enabled=true"
  })
  class PostgresTodo {

    @Autowired
    private MockMvc postgresMvc;

    @Autowired
    private JdbcTemplate postgresJdbc;

    @Test
    void countsOwnCompletionsBySeoulDateAcrossTheMonthBoundary() throws Exception {
      GuestSession guest = signUp(postgresMvc, postgresJdbc, "완료달력게스트");
      GuestSession other = signUp(postgresMvc, postgresJdbc, "타인완료달력");
      Instant monthStart = Instant.parse("2026-11-30T15:00:00Z");
      try {
        insertCalendarTodo(guest, "이전 달 완료", monthStart.minusSeconds(1));
        insertCalendarTodo(guest, "이번 달 첫 완료", monthStart);
        insertCalendarTodo(guest, "이번 달 두 번째 완료", monthStart.plusSeconds(60));
        insertCalendarTodo(guest, "다음 날 완료", monthStart.plusSeconds(86_400));
        insertCalendarTodo(other, "다른 게스트 완료", monthStart);
        insertTodo(postgresJdbc, guest.guestId(), PAST_DATE, 1, "미완료 할 일");

        String calendarUrl = COMPLETION_RECORDS_URL + "/calendar";
        postgresMvc.perform(get(calendarUrl).secure(true).cookie(guest.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.month").value("2026-12"))
            .andExpect(jsonPath("$.data.days.length()").value(31))
            .andExpect(jsonPath("$.data.days[0].date").value("2026-12-01"))
            .andExpect(jsonPath("$.data.days[0].completedCount").value(2))
            .andExpect(jsonPath("$.data.days[1].completedCount").value(1))
            .andExpect(jsonPath("$.data.days[2].completedCount").value(0));
        postgresMvc.perform(get(calendarUrl).secure(true).cookie(guest.cookie())
                .param("month", "2026-11"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.days[29].completedCount").value(1));
        postgresMvc.perform(get(calendarUrl).secure(true).cookie(guest.cookie())
                .param("month", "2026-13"))
            .andExpect(status().isBadRequest());
        postgresMvc.perform(head(calendarUrl).secure(true)).andExpect(status().isUnauthorized());
      } finally {
        postgresJdbc.update("delete from guest where guest_id in (?, ?)", guest.guestId(), other.guestId());
      }
    }

    private void insertCalendarTodo(GuestSession guest, String title, Instant completedAt) {
      UUID createRequestId = insertTodo(postgresJdbc, guest.guestId(), PAST_DATE, 1, title);
      postgresJdbc.update("update todo set completed_at = ? where guest_id = ? and create_request_id = ?",
          completedAt.atOffset(ZoneOffset.UTC), guest.guestId(), createRequestId);
    }

    @Test
    void reordersGeneralTodosAndKeepsSelectedTodoInItsSlot() throws Exception {
      String nickname = "정렬" + UUID.randomUUID().toString().substring(0, 8);
      GuestSession session = signUp(postgresMvc, postgresJdbc, nickname);
      try {
        insertTodo(postgresJdbc, session.guestId(), SEOUL_TODAY, 1, "첫 할 일");
        insertTodo(postgresJdbc, session.guestId(), SEOUL_TODAY, 2, "현재 할 일");
        insertTodo(postgresJdbc, session.guestId(), SEOUL_TODAY, 3, "마지막 할 일");

        List<Long> todoIds = findOrderedTodoIds(session.guestId());
        long selectedId = todoIds.get(1);
        postgresMvc.perform(selectCurrentTodoRequest(selectedId).cookie(session.cookie()))
            .andExpect(status().isNoContent());

        postgresMvc.perform(orderTodoRequest("""
                {"plannedDate": "%s", "todoIds": [%d, %d]}
                """.formatted(SEOUL_TODAY, todoIds.get(2), todoIds.get(0))).cookie(session.cookie()))
            .andExpect(status().isNoContent())
            .andExpect(content().string(""));

        assertThat(findOrderedTodoIds(session.guestId()))
            .containsExactly(todoIds.get(2), selectedId, todoIds.get(0));
        assertThat(postgresJdbc.queryForObject("select sort_order from todo where id = ?",
            Integer.class, selectedId)).isEqualTo(2);
        postgresMvc.perform(todosForDate(session, SEOUL_TODAY))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.currentTodo.todoId").value(selectedId))
            .andExpect(jsonPath("$.data.todos[*].title").value(contains("마지막 할 일", "첫 할 일")));
      } finally {
        postgresJdbc.update("delete from guest where guest_id = ?", session.guestId());
      }
    }

    @Test
    void completesCurrentTodoAndClearsSlotInSameTransaction() throws Exception {
      String nickname = "완료" + UUID.randomUUID().toString().substring(0, 8);
      GuestSession session = signUp(postgresMvc, postgresJdbc, nickname);
      try {
        long todoId = insertAndSelectCurrentTodo(session);

        postgresMvc.perform(completeTodoRequest(todoId).cookie(session.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.completedAt").value(NOW.toString()));

        OffsetDateTime completedAt = postgresJdbc.queryForObject(
            "select completed_at from todo where id = ?", OffsetDateTime.class, todoId);
        assertThat(completedAt).isNotNull();
        assertThat(completedAt.toInstant()).isEqualTo(NOW);
        assertThat(findPostgresCurrentTodoId(session.guestId())).isNull();

        // xmin은 현재 보이는 행 버전을 만든 트랜잭션 ID다.
        String completionXid = postgresJdbc.queryForObject(
            "select cast(xmin as text) from todo where id = ?", String.class, todoId);
        assertThat(completionXid).isEqualTo(findGuestRowXid(session.guestId()));
      } finally {
        postgresJdbc.update("delete from guest where guest_id = ?", session.guestId());
      }
    }

    @Test
    void deletesCurrentTodoAndClearsSlotInSameTransaction() throws Exception {
      String nickname = "삭제" + UUID.randomUUID().toString().substring(0, 8);
      GuestSession session = signUp(postgresMvc, postgresJdbc, nickname);
      try {
        long todoId = insertAndSelectCurrentTodo(session);

        // 별도 연결에서 삭제 전 스냅샷을 잡아 두면 삭제된 행의 xmax를 읽을 수 있다.
        try (Connection snapshot = Objects.requireNonNull(postgresJdbc.getDataSource())
            .getConnection()) {
          snapshot.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
          snapshot.setAutoCommit(false);
          assertThat(readTodoDeletionXid(snapshot, todoId)).isEqualTo("0");

          postgresMvc.perform(deleteTodoRequest(todoId).cookie(session.cookie()))
              .andExpect(status().isNoContent())
              .andExpect(content().string(""));

          assertThat(postgresJdbc.queryForObject("select count(*) from todo where id = ?",
              Long.class, todoId)).isZero();
          assertThat(findPostgresCurrentTodoId(session.guestId())).isNull();
          assertThat(readTodoDeletionXid(snapshot, todoId))
              .isNotEqualTo("0")
              .isEqualTo(findGuestRowXid(session.guestId()));
        }
      } finally {
        postgresJdbc.update("delete from guest where guest_id = ?", session.guestId());
      }
    }

    private long insertAndSelectCurrentTodo(GuestSession session) throws Exception {
      insertTodo(postgresJdbc, session.guestId(), SEOUL_TODAY, 1, "현재 할 일");
      long todoId = findOrderedTodoIds(session.guestId()).getFirst();
      postgresMvc.perform(selectCurrentTodoRequest(todoId).cookie(session.cookie()))
          .andExpect(status().isNoContent());
      assertThat(findPostgresCurrentTodoId(session.guestId())).isEqualTo(todoId);
      return todoId;
    }

    private Long findPostgresCurrentTodoId(long guestId) {
      return postgresJdbc.queryForObject("select current_todo_id from guest where guest_id = ?",
          Long.class, guestId);
    }

    private String findGuestRowXid(long guestId) {
      return postgresJdbc.queryForObject("select cast(xmin as text) from guest where guest_id = ?",
          String.class, guestId);
    }

    private String readTodoDeletionXid(Connection snapshot, long todoId) throws SQLException {
      try (var statement = snapshot.prepareStatement("select cast(xmax as text) from todo where id = ?")) {
        statement.setLong(1, todoId);
        try (var rows = statement.executeQuery()) {
          assertThat(rows.next()).isTrue();
          return rows.getString(1);
        }
      }
    }

    private List<Long> findOrderedTodoIds(long guestId) {
      return postgresJdbc.queryForList("""
          select id from todo where guest_id = ? and planned_date = ? order by sort_order, id
          """, Long.class, guestId, SEOUL_TODAY);
    }
  }

  private List<MvcResult> performOverlappingChanges(IntSupplier lockFirstRow, String table,
      MockHttpServletRequestBuilder firstRequest, MockHttpServletRequestBuilder secondRequest)
      throws Exception {
    AtomicReference<Thread> secondThread = new AtomicReference<>();
    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      List<Future<MvcResult>> requests = transactionTemplate.execute(transaction -> {
        int lockOwner = lockFirstRow.getAsInt();
        Future<MvcResult> first = executor.submit(() -> mockMvc.perform(firstRequest).andReturn());
        await("첫 요청의 DB 행 갱신 대기").pollInSameThread().atMost(5, SECONDS)
            .until(() -> countBlockedUpdates(lockOwner, table) == 1L);

        Future<MvcResult> second = executor.submit(() -> {
          secondThread.set(Thread.currentThread());
          return mockMvc.perform(secondRequest).andReturn();
        });
        // 두 번째 요청이 게스트 락에서 대기하면 DB 행 락을 풀어 첫 요청부터 커밋시킨다.
        await("두 번째 요청의 게스트 락 대기").pollInSameThread()
            .pollInterval(Duration.ofMillis(10)).atMost(5, SECONDS)
            .until(() -> isWaitingForGuestLock(secondThread.get()));
        return List.of(first, second);
      });
      return List.of(requests.getFirst().get(5, SECONDS), requests.getLast().get(5, SECONDS));
    }
  }

  private int lockTodoRow(long todoId) {
    jdbcTemplate.queryForObject("select id from todo where id = ? for update", Long.class, todoId);
    return jdbcTemplate.queryForObject("select session_id()", Integer.class);
  }

  private int lockGuestRow(long guestId) {
    jdbcTemplate.queryForObject("select guest_id from guest where guest_id = ? for update",
        Long.class, guestId);
    return jdbcTemplate.queryForObject("select session_id()", Integer.class);
  }

  private long countBlockedTodoUpdates(int lockOwner) {
    return countBlockedUpdates(lockOwner, "todo");
  }

  private long countBlockedUpdates(int lockOwner, String table) {
    return jdbcTemplate.queryForObject("""
        select count(*) from information_schema.sessions
        where blocker_id = ? and session_state = 'BLOCKED'
        and lower(executing_statement) like ?
        """, Long.class, lockOwner, "%update " + table + " %");
  }

  private boolean isWaitingForGuestLock(Thread thread) {
    return thread != null && thread.getState() == Thread.State.TIMED_WAITING
        && Arrays.stream(thread.getStackTrace())
        .anyMatch(frame -> TodoWriteExecutor.class.getName().equals(frame.getClassName())
            && "acquireLock".equals(frame.getMethodName()));
  }

  private MvcResult createAfterBarrier(GuestSession session, UUID createRequestId, CyclicBarrier start)
      throws Exception {
    start.await(5, SECONDS);
    return mockMvc.perform(createTodoRequest(session, createRequestId)).andReturn();
  }

  private MockHttpServletRequestBuilder createTodoRequest(GuestSession session, UUID createRequestId) {
    return createTodoRequest(session, """
        {"createRequestId": "%s", "title": "새 할 일", "plannedDate": "%s"}
        """.formatted(createRequestId, SEOUL_TODAY));
  }

  private MockHttpServletRequestBuilder createTodoRequest(GuestSession session, String body) {
    return post(TODOS_URL).secure(true).cookie(session.cookie())
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private void insertIncompleteTodos(long guestId, LocalDate date, int count) {
    for (int sortOrder = 1; sortOrder <= count; sortOrder++) {
      insertTodo(guestId, date, sortOrder, "기존 할 일 " + sortOrder);
    }
  }

  private Long countTodos(long guestId) {
    return jdbcTemplate.queryForObject("select count(*) from todo where guest_id = ?",
        Long.class, guestId);
  }

  private long countIncompleteTodos(long guestId, LocalDate date) {
    return jdbcTemplate.queryForObject("""
        select count(*) from todo where guest_id = ? and planned_date = ? and completed_at is null
        """, Long.class, guestId, date);
  }

  private GuestSession signUp(String nickname) throws Exception {
    return signUp(mockMvc, jdbcTemplate, nickname);
  }

  private static GuestSession signUp(MockMvc mockMvc, JdbcTemplate jdbcTemplate, String nickname)
      throws Exception {
    Cookie sessionCookie = mockMvc.perform(post("/api/v1/guests/signup").secure(true)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"nickname": "%s"}
                """.formatted(nickname)))
        .andExpect(status().isNoContent())
        .andExpect(cookie().exists(COOKIE_NAME))
        .andReturn().getResponse().getCookie(COOKIE_NAME);
    Long guestId = jdbcTemplate.queryForObject(
        "select guest_id from guest where nickname = ?", Long.class, nickname);
    return new GuestSession(guestId, sessionCookie);
  }

  private void insertTodo(long guestId, LocalDate date, int sortOrder, String title) {
    insertTodo(jdbcTemplate, guestId, date, sortOrder, title);
  }

  private long insertTodoAndGetId(long guestId, LocalDate date, int sortOrder, String title) {
    UUID createRequestId = insertTodo(jdbcTemplate, guestId, date, sortOrder, title);
    return findStoredTodoId(guestId, createRequestId);
  }

  private static UUID insertTodo(JdbcTemplate jdbcTemplate, long guestId, LocalDate date,
      int sortOrder, String title) {
    UUID createRequestId = UUID.randomUUID();
    jdbcTemplate.update("""
        insert into todo (guest_id, create_request_id, title, planned_date, sort_order,
                          version, created_at, last_modified_at)
        values (?, ?, ?, ?, ?, 0, current_timestamp, current_timestamp)
        """, guestId, createRequestId, title, date, sortOrder);
    return createRequestId;
  }

  private MockHttpServletRequestBuilder todoPatch(long todoId, String body) {
    return patch(TODOS_URL + "/{todoId}", todoId).secure(true)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private MockHttpServletRequestBuilder moveTodoRequest(long todoId, LocalDate plannedDate) {
    return patch(TODOS_URL + "/{todoId}/planned-date", todoId).secure(true)
        .contentType(MediaType.APPLICATION_JSON)
        .content("""
            {"plannedDate": "%s"}
            """.formatted(plannedDate));
  }

  private MockHttpServletRequestBuilder orderTodoRequest(String body) {
    return patch(TODOS_URL + "/order").secure(true)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private MockHttpServletRequestBuilder selectCurrentTodoRequest(long todoId) {
    return put(CURRENT_TODO_URL).secure(true)
        .contentType(MediaType.APPLICATION_JSON)
        .content("""
            {"todoId": %d}
            """.formatted(todoId));
  }

  private MockHttpServletRequestBuilder completeTodoRequest(long todoId) {
    return put(TODOS_URL + "/{todoId}/completion", todoId).secure(true);
  }

  private MockHttpServletRequestBuilder cancelCompletionRequest(long todoId) {
    return delete(TODOS_URL + "/{todoId}/completion", todoId).secure(true);
  }

  private MockHttpServletRequestBuilder deleteTodoRequest(long todoId) {
    return delete(TODOS_URL + "/{todoId}", todoId).secure(true);
  }

  private MockHttpServletRequestBuilder todosForDate(GuestSession session, LocalDate date) {
    return get(TODOS_URL).secure(true).cookie(session.cookie()).param("date", date.toString());
  }

  private MockHttpServletRequestBuilder completionRecordsRequest(LocalDate date) {
    return get(COMPLETION_RECORDS_URL).secure(true).param("date", date.toString());
  }

  private void assertCompletionRecord(GuestSession session, long todoId, String title,
      Instant completedAt) throws Exception {
    mockMvc.perform(completionRecordsRequest(SEOUL_TODAY).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.records[*].title").value(contains(title)))
        .andExpect(jsonPath("$.data.records[0].todoId").value(todoId))
        .andExpect(jsonPath("$.data.records[0].completedAt").value(completedAt.toString()));
  }

  private void assertNoCompletionRecords(GuestSession session) throws Exception {
    mockMvc.perform(completionRecordsRequest(SEOUL_TODAY).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.date").value(SEOUL_TODAY.toString()))
        .andExpect(jsonPath("$.data.records").isArray())
        .andExpect(jsonPath("$.data.records").isEmpty());
  }

  private void insertCompletedTodo(long guestId, LocalDate date, int sortOrder, String title,
      Instant completedAt) {
    jdbcTemplate.update("""
        insert into todo (guest_id, create_request_id, title, planned_date, sort_order, completed_at,
                          version, created_at, last_modified_at)
        values (?, ?, ?, ?, ?, ?, 0, current_timestamp, current_timestamp)
        """, guestId, UUID.randomUUID(), title, date, sortOrder, completedAt.atOffset(ZoneOffset.UTC));
  }

  private <T> T performAndVerifyFocusUnchanged(GuestSession session, Callable<T> request)
      throws Exception {
    long persistedFocusMs = 120_000L;
    long visitFocusMs = 45_000L;
    long todayFocusMs = persistedFocusMs + visitFocusMs;
    jdbcTemplate.update("""
        insert into daily_focus (guest_id, focus_date, total_focus_ms, created_at, last_modified_at)
        values (?, ?, ?, current_timestamp, current_timestamp)
        """, session.guestId(), SEOUL_TODAY, persistedFocusMs);

    TimerDurations durations = new TimerDurations(1500, 300, 900);
    long durationMs = durations.durationMs(TimerState.Phase.FOCUS);
    Instant startedAt = NOW.minusMillis(visitFocusMs);
    TimerState running = new TimerState(UUID.randomUUID(), TimerState.Phase.FOCUS,
        TimerState.Status.RUNNING, durationMs, startedAt, startedAt.plusMillis(durationMs),
        null, durations, 0);
    timerStore.update(session.guestId(), current -> running);
    DailyFocusId dailyFocusId = new DailyFocusId(session.guestId(), SEOUL_TODAY);

    try {
      // DB 저장분과 이번 방문 정산분을 준비하고 고정 시각에서 요청 전후를 비교한다.
      TimerState settledTimer = focusSettlementService.settle(session.guestId(), NOW).orElseThrow();
      String timerBefore = mockMvc.perform(get(TIMER_URL).secure(true).cookie(session.cookie()))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.status").value("RUNNING"))
          .andExpect(jsonPath("$.data.endsAt").value(running.endsAt().toString()))
          .andExpect(jsonPath("$.data.serverNow").value(NOW.toString()))
          .andReturn().getResponse().getContentAsString();
      assertFocusTotals(session, todayFocusMs, visitFocusMs);

      T response = request.call();

      assertTimerUnchanged(session, settledTimer, timerBefore);
      assertFocusTotals(session, todayFocusMs, visitFocusMs);
      assertThat(jdbcTemplate.queryForObject("""
          select total_focus_ms from daily_focus where guest_id = ? and focus_date = ?
          """, Long.class, session.guestId(), SEOUL_TODAY)).isEqualTo(persistedFocusMs);
      return response;
    } finally {
      // 테스트 정산분은 H2 종료 시 PostgreSQL 저장 배치의 대상에서 정리한다.
      visitStore.removePendingWritesById(dailyFocusId);
    }
  }

  private void assertTimerUnchanged(GuestSession session, TimerState timer, String originalResponse)
      throws Exception {
    mockMvc.perform(get(TIMER_URL).secure(true).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(content().json(originalResponse));
    assertThat(timerStore.find(session.guestId())).contains(timer);
  }

  private void assertFocusTotals(GuestSession session, long todayFocusMs, long visitFocusMs)
      throws Exception {
    mockMvc.perform(get(FOCUS_SUMMARY_URL).secure(true).cookie(session.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.focusDate").value(SEOUL_TODAY.toString()))
        .andExpect(jsonPath("$.data.todayFocusMs").value(todayFocusMs))
        .andExpect(jsonPath("$.data.visitFocusMs").value(visitFocusMs));
  }

  private long insertTodoWithReferenceTimes(long guestId) {
    return insertTodoWithReferenceTimes(guestId, SEOUL_TODAY);
  }

  private long insertTodoWithReferenceTimes(long guestId, LocalDate date) {
    UUID createRequestId = UUID.randomUUID();
    jdbcTemplate.update("""
        insert into todo (guest_id, create_request_id, title, planned_date, sort_order,
                          reference_start_time, reference_end_time, version, created_at, last_modified_at)
        values (?, ?, ?, ?, 1, ?, ?, 0, current_timestamp, current_timestamp)
        """, guestId, createRequestId, ORIGINAL_TITLE, date,
        REFERENCE_START_TIME, REFERENCE_END_TIME);
    return findStoredTodoId(guestId, createRequestId);
  }

  private long findStoredTodoId(long guestId, UUID createRequestId) {
    return jdbcTemplate.queryForObject("select id from todo where guest_id = ? and create_request_id = ?",
        Long.class, guestId, createRequestId);
  }

  private Instant findCompletedAt(long todoId) {
    OffsetDateTime completedAt = jdbcTemplate.queryForObject(
        "select completed_at from todo where id = ?", OffsetDateTime.class, todoId);
    return completedAt == null ? null : completedAt.toInstant();
  }

  private Long findCurrentTodoId(long guestId) {
    return jdbcTemplate.queryForObject("select current_todo_id from guest where guest_id = ?",
        Long.class, guestId);
  }

  private StoredTodo findStoredTodo(long todoId) {
    return jdbcTemplate.queryForObject("""
        select title, planned_date, sort_order, reference_start_time, reference_end_time, version
        from todo where id = ?
        """, (row, index) -> new StoredTodo(row.getString("title"),
        row.getObject("planned_date", LocalDate.class), row.getInt("sort_order"),
        row.getObject("reference_start_time", LocalTime.class),
        row.getObject("reference_end_time", LocalTime.class), row.getInt("version")), todoId);
  }

  private record GuestSession(long guestId, Cookie cookie) {
  }

  private record StoredTodo(String title, LocalDate plannedDate, int sortOrder,
                            LocalTime referenceStartTime, LocalTime referenceEndTime, int version) {
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class FixedClockConfig {

    @Bean
    @Primary
    Clock todoQueryClock() {
      return Clock.fixed(NOW, ZoneOffset.UTC);
    }
  }
}
