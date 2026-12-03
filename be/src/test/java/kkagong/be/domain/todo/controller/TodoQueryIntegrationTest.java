package kkagong.be.domain.todo.controller;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import kkagong.be.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:todo-query;MODE=PostgreSQL;"
        + "INIT=CREATE DOMAIN IF NOT EXISTS TIMESTAMPTZ AS TIMESTAMP WITH TIME ZONE",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.datasource.hikari.auto-commit=true",
    "spring.jpa.hibernate.ddl-auto=none",
    "spring.jpa.show-sql=false",
    "spring.flyway.enabled=true"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TodoQueryIntegrationTest.FixedClockConfig.class)
class TodoQueryIntegrationTest {

  private static final String TODOS_URL = "/api/v1/todos";
  private static final String COOKIE_NAME = "guestId";
  // UTC는 12월 2일이고 서울은 12월 3일인 시각에서 기본 조회일을 검증한다.
  private static final Instant NOW = Instant.parse("2026-12-02T15:01:00Z");
  private static final LocalDate SEOUL_TODAY = LocalDate.of(2026, 12, 3);
  private static final LocalDate PAST_DATE = LocalDate.of(2026, 12, 2);

  @Autowired
  private MockMvc mockMvc;

  @Autowired
  private JdbcTemplate jdbcTemplate;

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
    insertTwentyNineIncompleteTodos(session.guestId());
    UUID createRequestId = UUID.randomUUID();

    MvcResult created = mockMvc.perform(createTodoRequest(session, createRequestId))
        .andExpect(status().isCreated())
        .andReturn();

    Long storedTodoId = jdbcTemplate.queryForObject("""
        select id from todo where guest_id = ? and create_request_id = ?
        """, Long.class, session.guestId(), createRequestId);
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
    insertTwentyNineIncompleteTodos(session.guestId());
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

  private MvcResult createAfterBarrier(GuestSession session, UUID createRequestId, CyclicBarrier start)
      throws Exception {
    start.await(5, SECONDS);
    return mockMvc.perform(createTodoRequest(session, createRequestId)).andReturn();
  }

  private MockHttpServletRequestBuilder createTodoRequest(GuestSession session, UUID createRequestId) {
    return post(TODOS_URL).secure(true).cookie(session.cookie())
        .contentType(MediaType.APPLICATION_JSON)
        .content("""
            {"createRequestId": "%s", "title": "새 할 일", "plannedDate": "%s"}
            """.formatted(createRequestId, SEOUL_TODAY));
  }

  private void insertTwentyNineIncompleteTodos(long guestId) {
    for (int sortOrder = 1; sortOrder <= 29; sortOrder++) {
      insertTodo(guestId, SEOUL_TODAY, sortOrder, "기존 할 일 " + sortOrder);
    }
  }

  private Long countTodos(long guestId) {
    return jdbcTemplate.queryForObject("select count(*) from todo where guest_id = ?",
        Long.class, guestId);
  }

  private GuestSession signUp(String nickname) throws Exception {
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
    jdbcTemplate.update("""
        insert into todo (guest_id, create_request_id, title, planned_date, sort_order)
        values (?, ?, ?, ?, ?)
        """, guestId, UUID.randomUUID(), title, date, sortOrder);
  }

  private record GuestSession(long guestId, Cookie cookie) {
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
