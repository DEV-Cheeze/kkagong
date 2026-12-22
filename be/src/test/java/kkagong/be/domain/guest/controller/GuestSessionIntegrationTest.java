package kkagong.be.domain.guest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.service.GuestRetentionService;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.repository.DailyFocusRepository;
import kkagong.be.domain.guest.service.AuthService;
import kkagong.be.domain.guest.service.FocusSettlementScheduler;
import kkagong.be.domain.guest.service.FocusSettlementService;
import kkagong.be.domain.guest.service.FocusSummaryService;
import kkagong.be.domain.guest.service.GuestDeleted;
import kkagong.be.domain.guest.service.GuestDeletionService;
import kkagong.be.domain.guest.service.InMemoryVisitStore;
import kkagong.be.domain.timer.entity.TimerDurations;
import kkagong.be.domain.timer.dto.response.TimerNext;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.enums.TimerAction;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.domain.timer.service.TaskService;
import kkagong.be.domain.timer.service.TimerStatePublisher;
import kkagong.be.global.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.show-sql=false",
    "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = Replace.ANY)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GuestSessionIntegrationTest {

  private static final String SIGNUP_URL = "/api/v1/guests/signup";
  private static final String ME_URL = "/api/v1/guests/me";
  private static final String FOCUS_SUMMARY_URL = ME_URL + "/focus-summary";
  private static final String SOUND_SETTINGS_URL = ME_URL + "/sound-settings";
  private static final String ROOM_MEMBERSHIP_URL = "/api/v1/rooms/me";
  private static final String TIMER_URL = "/api/v1/timer";
  private static final String TIMER_ACTIONS_URL = TIMER_URL + "/actions";
  private static final String PROFILE_URL = ME_URL + "/profile";
  private static final String TIMER_SETTINGS_URL = ME_URL + "/timer-settings";
  private static final TimerDurations DEFAULT_DURATIONS = new TimerDurations(1500, 300, 900);
  private static final OffsetDateTime FOCUS_SUMMARY_QUERY_TIME =
      OffsetDateTime.parse("2026-08-03T12:00:00+09:00");
  private static final String COOKIE_NAME = "guestId";

  @Autowired
  private MockMvc mockMvc;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Autowired
  private ConfigurableApplicationContext applicationContext;

  @Autowired
  private InMemoryTimerStore timerStore;

  @Autowired
  private TaskService taskService;

  @Autowired
  private FocusSettlementScheduler focusSettlementScheduler;

  @Autowired
  private FocusSettlementService focusSettlementService;

  @Autowired
  private FocusSummaryService focusSummaryService;

  @Autowired
  private InMemoryVisitStore visitStore;

  @Autowired
  private GuestDeletionService guestDeletionService;

  @Autowired
  private GuestRetentionService guestRetentionService;

  @Autowired
  private PlatformTransactionManager transactionManager;

  @MockitoBean(name = "focusSettlementTaskScheduler")
  private TaskScheduler focusSettlementTaskScheduler;

  @MockitoBean
  private TimerStatePublisher publisher;

  @MockitoSpyBean
  private Clock timerClock;

  @MockitoSpyBean
  private DailyFocusRepository dailyFocusRepository;

  @MockitoSpyBean
  private AuthService authService;

  @BeforeEach
  void clearGuests() {
    jdbcTemplate.update("delete from daily_focus");
    jdbcTemplate.update("delete from guest_setting");
    jdbcTemplate.update("delete from guest");
  }

  @Test
  void timerActionsUseAuthenticatedGuestAndReturnTheActionResult() throws Exception {
    Cookie session = signUp("타이머게스트");
    Long guestId = guestIdOf("타이머게스트");
    jdbcTemplate.update("update guest_setting set focus_seconds = 2400 where guest_id = ?", guestId);

    mockMvc.perform(timerActionRequest("""
            {"action":"START"}
            """).cookie(session))
        .andExpect(status().isOk())
        .andExpect(content().json("""
            {"code":200,"message":"응답 성공","data":null}
            """));

    TimerState started = timerStore.find(guestId).orElseThrow();
    assertThat(started.status()).isEqualTo(TimerState.Status.RUNNING);
    assertThat(started.durationMs()).isEqualTo(40 * 60_000L);

    for (String action : new String[] {"PAUSE", "RESUME", "STOP"}) {
      mockMvc.perform(timerActionRequest("""
              {"action":"%s","intervalId":"%s"}
              """.formatted(action, started.intervalId())).cookie(session))
          .andExpect(status().isOk())
          .andExpect(content().json("""
              {"code":200,"message":"응답 성공","data":null}
              """));
    }

    TimerState stopped = timerStore.find(guestId).orElseThrow();
    assertThat(stopped.status()).isEqualTo(TimerState.Status.READY);
    assertThat(stopped.intervalId()).isNull();

    mockMvc.perform(timerActionRequest("""
            {"action":"STOP","intervalId":"%s"}
            """.formatted(started.intervalId())).cookie(session))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.TIMER_INTERVAL_MISMATCH.getMessage()));
  }

  @Test
  void timerActionsRequireGuestCookie() throws Exception {
    expectUnauthorized(timerActionRequest("""
        {"action":"START"}
        """), ErrorCode.UNAUTHORIZED);
  }

  @Test
  void timerActionRejectsMalformedIntervalId() throws Exception {
    Cookie session = signUp("구간검증게스트");

    mockMvc.perform(timerActionRequest("""
            {"action":"PAUSE","intervalId":"invalid"}
            """).cookie(session))
        .andExpect(status().isBadRequest());

    assertThat(timerStore.find(guestIdOf("구간검증게스트"))).isEmpty();
  }

  @ParameterizedTest
  @EnumSource(TimerAction.class)
  void expiredTimerActionReturnsConflictAndPublishesReadyOnce(TimerAction action) throws Exception {
    Cookie session = signUp("만료조작게스트");
    Long guestId = guestIdOf("만료조작게스트");
    disableAutoTransition(session);
    TimerState expired = storeExpiredFocus(guestId);

    mockMvc.perform(timerActionRequest("""
            {"action":"%s","intervalId":"%s"}
            """.formatted(action, expired.intervalId())).cookie(session))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value(ErrorCode.TIMER_INTERVAL_MISMATCH.getMessage()));

    TimerState ready = timerStore.find(guestId).orElseThrow();
    assertThat(ready.status()).isEqualTo(TimerState.Status.READY);
    assertThat(ready.phase()).isEqualTo(TimerState.Phase.SHORT_BREAK);
    verify(publisher).publishReady(guestId, ready);
    verifyNoMoreInteractions(publisher);
  }

  @Test
  void timerQueryReturnsReadyWithConfiguredFocusDuration() throws Exception {
    Cookie session = signUp("타이머초기조회");
    Long guestId = guestIdOf("타이머초기조회");
    jdbcTemplate.update("update guest_setting set focus_seconds = 2400 where guest_id = ?", guestId);
    assertThat(timerStore.find(guestId)).isEmpty();

    mockMvc.perform(get(TIMER_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.phase").value("FOCUS"))
        .andExpect(jsonPath("$.data.status").value("READY"))
        .andExpect(jsonPath("$.data.durationMs").value(40 * 60_000L))
        .andExpect(jsonPath("$.data.serverNow").exists())
        .andExpect(jsonPath("$.data.intervalId").doesNotExist())
        .andExpect(jsonPath("$.data.endsAt").doesNotExist())
        .andExpect(jsonPath("$.data.remainingMs").doesNotExist());

    assertThat(timerStore.find(guestId)).isEmpty();
  }

  @Test
  void timerQueryRestoresPausedRemainingTime() throws Exception {
    Cookie session = signUp("일시정지게스트");
    Long guestId = guestIdOf("일시정지게스트");
    UUID intervalId = UUID.randomUUID();
    long durationMs = 25 * 60_000L;
    long remainingMs = 17 * 60_000L + 24_000L;
    TimerState paused = new TimerState(intervalId, TimerState.Phase.FOCUS, TimerState.Status.PAUSED,
        durationMs, null, null, remainingMs, DEFAULT_DURATIONS, 0);
    timerStore.update(guestId, current -> paused);

    mockMvc.perform(get(TIMER_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.intervalId").value(intervalId.toString()))
        .andExpect(jsonPath("$.data.phase").value("FOCUS"))
        .andExpect(jsonPath("$.data.status").value("PAUSED"))
        .andExpect(jsonPath("$.data.durationMs").value(durationMs))
        .andExpect(jsonPath("$.data.remainingMs").value(remainingMs))
        .andExpect(jsonPath("$.data.endsAt").doesNotExist());

    assertThat(timerStore.find(guestId)).contains(paused);
  }

  @Test
  void timerQueryFinishesExpiredRunningInterval() throws Exception {
    Cookie session = signUp("만료조회게스트");
    Long guestId = guestIdOf("만료조회게스트");
    disableAutoTransition(session);
    storeExpiredFocus(guestId);

    mockMvc.perform(get(TIMER_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.phase").value("SHORT_BREAK"))
        .andExpect(jsonPath("$.data.status").value("READY"))
        .andExpect(jsonPath("$.data.durationMs").value(5 * 60_000L))
        .andExpect(jsonPath("$.data.intervalId").doesNotExist())
        .andExpect(jsonPath("$.data.endsAt").doesNotExist())
        .andExpect(jsonPath("$.data.remainingMs").doesNotExist());

    TimerState ready = new TimerState(null, TimerState.Phase.SHORT_BREAK,
        TimerState.Status.READY, 5 * 60_000L, null, null, null, DEFAULT_DURATIONS, 1);
    assertThat(timerStore.find(guestId)).contains(ready);
    verify(publisher).publishReady(guestId, ready);

    mockMvc.perform(get(TIMER_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.phase").value("SHORT_BREAK"))
        .andExpect(jsonPath("$.data.status").value("READY"));

    verifyNoMoreInteractions(publisher);
  }

  @Test
  void profileChangesRemainVisibleWithTheSameCookie() throws Exception {
    Cookie session = signUp("기존게스트");
    Long guestId = guestIdOf("기존게스트");

    mockMvc.perform(profilePatch("""
            {"drinkType":"CafeLatte_ICE"}
            """).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.nickname").value("기존게스트"))
        .andExpect(jsonPath("$.data.drinkType").value("CafeLatte_ICE"));

    mockMvc.perform(profilePatch("""
            {"nickname":"\u3000123456789012 "}
            """).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.nickname").value("123456789012"))
        .andExpect(jsonPath("$.data.characterType").value("Default_Male"))
        .andExpect(jsonPath("$.data.drinkType").value("CafeLatte_ICE"));

    mockMvc.perform(post(ME_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.guestProfile.nickname").value("123456789012"))
        .andExpect(jsonPath("$.data.guestProfile.characterType").value("Default_Male"))
        .andExpect(jsonPath("$.data.guestProfile.drinkType").value("CafeLatte_ICE"));

    assertThat(guestIdOf("123456789012")).isEqualTo(guestId);
    assertThat(jdbcTemplate.queryForObject("select count(*) from guest", Long.class)).isEqualTo(1L);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "\u3000", "1234567890123"})
  void invalidNicknameDoesNotChangeTheStoredProfile(String nickname) throws Exception {
    Cookie session = signUp("기존게스트");

    mockMvc.perform(profilePatch("""
            {"nickname":"%s","drinkType":"CafeLatte_ICE"}
            """.formatted(nickname)).cookie(session))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(400));

    mockMvc.perform(post(ME_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.guestProfile.nickname").value("기존게스트"))
        .andExpect(jsonPath("$.data.guestProfile.drinkType").value("Americano_ICE"));
  }

  @Test
  void profilePatchRequiresGuestCookie() throws Exception {
    expectUnauthorized(profilePatch("""
        {"nickname":"까공"}
        """), ErrorCode.UNAUTHORIZED);
  }

  @Test
  void timerSettingsPatchPersistsChangesForTheAuthenticatedGuest() throws Exception {
    Cookie session = signUp("타이머설정게스트");
    Cookie otherSession = signUp("별도설정게스트");

    mockMvc.perform(timerSettingsPatch("""
            {"focusSeconds":3000,"shortBreakSeconds":600,"longBreakSeconds":1200,"autoTransition":true}
            """).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.focusSeconds").value(3000))
        .andExpect(jsonPath("$.data.shortBreakSeconds").value(600))
        .andExpect(jsonPath("$.data.longBreakSeconds").value(1200))
        .andExpect(jsonPath("$.data.autoTransition").value(true));

    mockMvc.perform(timerSettingsPatch("""
            {"focusSeconds":1200,"autoTransition":false}
            """).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.focusSeconds").value(1200))
        .andExpect(jsonPath("$.data.shortBreakSeconds").value(600))
        .andExpect(jsonPath("$.data.longBreakSeconds").value(1200))
        .andExpect(jsonPath("$.data.autoTransition").value(false));

    expectTimerSettings(session, 1200, 600, 1200, false);
    expectTimerSettings(otherSession, 1500, 300, 900, true);
  }

  @Test
  void updatedDurationsApplyFromTheNextFocus() throws Exception {
    Cookie session = signUp("타이머길이검증");
    Long guestId = guestIdOf("타이머길이검증");
    disableAutoTransition(session);
    Instant startedAt = Instant.now();
    when(timerClock.instant()).thenReturn(startedAt);

    mockMvc.perform(timerActionRequest("{\"action\":\"START\"}").cookie(session))
        .andExpect(status().isOk());
    TimerState started = timerStore.find(guestId).orElseThrow();
    assertThat(started.appliedDurations()).isEqualTo(DEFAULT_DURATIONS);
    assertThat(started.endsAt()).isEqualTo(startedAt.plusSeconds(25 * 60));

    Instant afterTenMinutes = startedAt.plusSeconds(10 * 60);
    when(timerClock.instant()).thenReturn(afterTenMinutes);
    mockMvc.perform(timerSettingsPatch("""
            {"focusSeconds":3000,"shortBreakSeconds":600,"longBreakSeconds":1200}
            """).cookie(session))
        .andExpect(status().isOk());
    assertThat(timerStore.find(guestId)).contains(started);

    mockMvc.perform(timerActionRequest("""
            {"action":"PAUSE","intervalId":"%s"}
            """.formatted(started.intervalId())).cookie(session))
        .andExpect(status().isOk());
    mockMvc.perform(get(TIMER_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("PAUSED"))
        .andExpect(jsonPath("$.data.durationMs").value(25 * 60_000L))
        .andExpect(jsonPath("$.data.remainingMs").value(15 * 60_000L));

    Instant resumedAt = afterTenMinutes.plusSeconds(60);
    when(timerClock.instant()).thenReturn(resumedAt);
    mockMvc.perform(timerActionRequest("""
            {"action":"RESUME","intervalId":"%s"}
            """.formatted(started.intervalId())).cookie(session))
        .andExpect(status().isOk());
    TimerState resumed = timerStore.find(guestId).orElseThrow();
    assertThat(resumed.endsAt()).isEqualTo(resumedAt.plusSeconds(15 * 60));

    // 조회 시각을 종료 시각으로 옮겨 실제 시간이 지나기 전에 만료 경로를 검증한다.
    when(timerClock.instant()).thenReturn(resumed.endsAt());
    mockMvc.perform(get(TIMER_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.phase").value("SHORT_BREAK"))
        .andExpect(jsonPath("$.data.status").value("READY"))
        .andExpect(jsonPath("$.data.durationMs").value(5 * 60_000L));

    mockMvc.perform(timerActionRequest("{\"action\":\"START\"}").cookie(session))
        .andExpect(status().isOk());
    TimerState runningBreak = timerStore.find(guestId).orElseThrow();
    assertThat(runningBreak.phase()).isEqualTo(TimerState.Phase.SHORT_BREAK);
    assertThat(runningBreak.endsAt()).isEqualTo(resumed.endsAt().plusSeconds(5 * 60));
    assertThat(runningBreak.appliedDurations()).isEqualTo(DEFAULT_DURATIONS);

    when(timerClock.instant()).thenReturn(runningBreak.endsAt());
    mockMvc.perform(get(TIMER_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.phase").value("FOCUS"))
        .andExpect(jsonPath("$.data.status").value("READY"))
        .andExpect(jsonPath("$.data.durationMs").value(50 * 60_000L));

    mockMvc.perform(timerActionRequest("{\"action\":\"START\"}").cookie(session))
        .andExpect(status().isOk());
    TimerState nextFocus = timerStore.find(guestId).orElseThrow();
    assertThat(nextFocus.status()).isEqualTo(TimerState.Status.RUNNING);
    assertThat(nextFocus.phase()).isEqualTo(TimerState.Phase.FOCUS);
    assertThat(nextFocus.endsAt()).isEqualTo(runningBreak.endsAt().plusSeconds(50 * 60));
    assertThat(nextFocus.appliedDurations()).isEqualTo(new TimerDurations(3000, 600, 1200));
  }

  @Test
  void enablingWhilePausedStartsTheNextIntervalAtTheScheduledDeadline() throws Exception {
    Cookie session = signUp("일시정지자동전환");
    Long guestId = guestIdOf("일시정지자동전환");
    disableAutoTransition(session);
    Instant startedAt = Instant.now();
    when(timerClock.instant()).thenReturn(startedAt);
    mockMvc.perform(timerActionRequest("{\"action\":\"START\"}").cookie(session))
        .andExpect(status().isOk());
    TimerState focus = timerStore.find(guestId).orElseThrow();

    // 10분 경과 후 일시정지한 채로 길이와 자동 전환을 함께 변경한다.
    when(timerClock.instant()).thenReturn(startedAt.plusSeconds(10 * 60));
    mockMvc.perform(timerActionRequest("""
            {"action":"PAUSE","intervalId":"%s"}
            """.formatted(focus.intervalId())).cookie(session))
        .andExpect(status().isOk());
    TimerState paused = timerStore.find(guestId).orElseThrow();
    mockMvc.perform(timerSettingsPatch("""
            {"focusSeconds":3000,"shortBreakSeconds":600,"longBreakSeconds":1200,"autoTransition":true}
            """).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.autoTransition").value(true));
    assertThat(paused.status()).isEqualTo(TimerState.Status.PAUSED);
    assertThat(paused.pausedRemainingMs()).isEqualTo(15 * 60_000L);
    assertThat(timerStore.find(guestId)).contains(paused);
    verify(publisher).publishRunning(guestId, focus, startedAt, null);
    verify(publisher).publishPaused(guestId, paused);
    verifyNoMoreInteractions(publisher);

    Instant resumedAt = startedAt.plusSeconds(11 * 60);
    when(timerClock.instant()).thenReturn(resumedAt);
    mockMvc.perform(timerActionRequest("""
            {"action":"RESUME","intervalId":"%s"}
            """.formatted(focus.intervalId())).cookie(session))
        .andExpect(status().isOk());
    TimerState resumed = timerStore.find(guestId).orElseThrow();

    // 예약보다 늦게 조회한 경우에도 이전 종료 시각부터 5분간 휴식하도록 전환한다.
    Instant processedAt = resumed.endsAt().plusSeconds(3);
    when(timerClock.instant()).thenReturn(processedAt);
    mockMvc.perform(get(TIMER_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.phase").value("SHORT_BREAK"))
        .andExpect(jsonPath("$.data.status").value("RUNNING"))
        .andExpect(jsonPath("$.data.durationMs").value(5 * 60_000L));
    TimerState runningBreak = timerStore.find(guestId).orElseThrow();
    assertThat(runningBreak.intervalId()).isNotNull().isNotEqualTo(focus.intervalId());
    assertThat(runningBreak.runningSince()).isEqualTo(resumed.endsAt());
    assertThat(runningBreak.endsAt()).isEqualTo(resumed.endsAt().plusSeconds(5 * 60));
    assertThat(runningBreak.appliedDurations()).isEqualTo(DEFAULT_DURATIONS);

    // 휴식의 자연 종료로 시작한 집중에는 변경된 길이가 적용된다.
    when(timerClock.instant()).thenReturn(runningBreak.endsAt());
    mockMvc.perform(get(TIMER_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.phase").value("FOCUS"))
        .andExpect(jsonPath("$.data.status").value("RUNNING"))
        .andExpect(jsonPath("$.data.durationMs").value(50 * 60_000L));
    TimerState nextFocus = timerStore.find(guestId).orElseThrow();
    assertThat(nextFocus.intervalId()).isNotNull().isNotEqualTo(runningBreak.intervalId());
    assertThat(nextFocus.endsAt()).isEqualTo(runningBreak.endsAt().plusSeconds(50 * 60));
    assertThat(nextFocus.appliedDurations()).isEqualTo(new TimerDurations(3000, 600, 1200));
    verify(publisher).publishRunning(guestId, resumed, resumedAt,
        new TimerNext(TimerState.Phase.SHORT_BREAK, 5 * 60_000L));
    verify(publisher).publishRunning(guestId, runningBreak, processedAt,
        new TimerNext(TimerState.Phase.FOCUS, 50 * 60_000L));
    verify(publisher).publishRunning(guestId, nextFocus, runningBreak.endsAt(),
        new TimerNext(TimerState.Phase.SHORT_BREAK, 10 * 60_000L));
    verifyNoMoreInteractions(publisher);
  }

  @Test
  void enablingWhileReadyWaitsForStartAndDisablingWhileRunningLeavesTheNextBreakReady()
      throws Exception {
    Cookie session = signUp("대기중자동전환");
    Long guestId = guestIdOf("대기중자동전환");
    disableAutoTransition(session);
    Instant startedAt = Instant.now();
    when(timerClock.instant()).thenReturn(startedAt);

    mockMvc.perform(timerSettingsPatch("{\"autoTransition\":true}").cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.autoTransition").value(true));
    mockMvc.perform(get(TIMER_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("READY"));
    assertThat(timerStore.find(guestId)).isEmpty();

    mockMvc.perform(timerActionRequest("{\"action\":\"START\"}").cookie(session))
        .andExpect(status().isOk());
    TimerState focus = timerStore.find(guestId).orElseThrow();
    mockMvc.perform(get(TIMER_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.next.phase").value("SHORT_BREAK"))
        .andExpect(jsonPath("$.data.next.durationMs").value(5 * 60_000L));
    mockMvc.perform(timerSettingsPatch("{\"autoTransition\":false}").cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.autoTransition").value(false));
    assertThat(timerStore.find(guestId)).contains(focus);

    when(timerClock.instant()).thenReturn(focus.endsAt());
    mockMvc.perform(get(TIMER_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.phase").value("SHORT_BREAK"))
        .andExpect(jsonPath("$.data.status").value("READY"))
        .andExpect(jsonPath("$.data.intervalId").doesNotExist());
    verify(publisher).publishRunning(guestId, focus, startedAt,
        new TimerNext(TimerState.Phase.SHORT_BREAK, 5 * 60_000L));
    verify(publisher).publishPersonalRunning(guestId, focus, startedAt, null);
    verify(publisher).publishReady(guestId, timerStore.find(guestId).orElseThrow());
    verifyNoMoreInteractions(publisher);
  }

  @Test
  void enablingAutoTransitionWhileWaitingForBreakAppliesAfterManualBreakEnds() throws Exception {
    Cookie session = signUp("휴식대기자동전환");
    Long guestId = guestIdOf("휴식대기자동전환");
    disableAutoTransition(session);
    Instant startedAt = Instant.now();
    when(timerClock.instant()).thenReturn(startedAt);
    mockMvc.perform(timerActionRequest("{\"action\":\"START\"}").cookie(session))
        .andExpect(status().isOk());
    TimerState focus = timerStore.find(guestId).orElseThrow();

    // 자동 전환이 OFF인 집중을 자연 종료시켜 일반 휴식 대기 상태를 만든다.
    when(timerClock.instant()).thenReturn(focus.endsAt());
    taskService.finishIfDue(guestId, focus.intervalId(), focus.endsAt());
    TimerState readyBreak = timerStore.find(guestId).orElseThrow();
    assertThat(readyBreak.phase()).isEqualTo(TimerState.Phase.SHORT_BREAK);
    assertThat(readyBreak.status()).isEqualTo(TimerState.Status.READY);

    mockMvc.perform(timerSettingsPatch("{\"autoTransition\":true}").cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.autoTransition").value(true));

    Instant breakStartedAt = focus.endsAt().plusSeconds(60);
    when(timerClock.instant()).thenReturn(breakStartedAt);
    mockMvc.perform(get(TIMER_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.phase").value("SHORT_BREAK"))
        .andExpect(jsonPath("$.data.status").value("READY"))
        .andExpect(jsonPath("$.data.intervalId").doesNotExist());
    assertThat(timerStore.find(guestId)).contains(readyBreak);
    verify(publisher).publishRunning(guestId, focus, startedAt, null);
    verify(publisher).publishReady(guestId, readyBreak);
    verifyNoMoreInteractions(publisher);

    mockMvc.perform(timerActionRequest("{\"action\":\"START\"}").cookie(session))
        .andExpect(status().isOk());
    TimerState runningBreak = timerStore.find(guestId).orElseThrow();
    assertThat(runningBreak.phase()).isEqualTo(TimerState.Phase.SHORT_BREAK);
    assertThat(runningBreak.status()).isEqualTo(TimerState.Status.RUNNING);
    assertThat(runningBreak.runningSince()).isEqualTo(breakStartedAt);

    // 예약 작업이 호출하는 종료 메서드로 휴식을 끝내고 조회 전에 자동 시작을 확인한다.
    when(timerClock.instant()).thenReturn(runningBreak.endsAt());
    taskService.finishIfDue(guestId, runningBreak.intervalId(), runningBreak.endsAt());
    TimerState nextFocus = timerStore.find(guestId).orElseThrow();
    assertThat(nextFocus.phase()).isEqualTo(TimerState.Phase.FOCUS);
    assertThat(nextFocus.status()).isEqualTo(TimerState.Status.RUNNING);
    assertThat(nextFocus.intervalId()).isNotNull().isNotEqualTo(runningBreak.intervalId());
    assertThat(nextFocus.runningSince()).isEqualTo(runningBreak.endsAt());
    verify(publisher).publishRunning(guestId, runningBreak, breakStartedAt,
        new TimerNext(TimerState.Phase.FOCUS, 25 * 60_000L));
    verify(publisher).publishRunning(guestId, nextFocus, runningBreak.endsAt(),
        new TimerNext(TimerState.Phase.SHORT_BREAK, 5 * 60_000L));
    verifyNoMoreInteractions(publisher);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void fourthFocusCompletionLeadsToLongBreakAndResetsTheCycle(boolean autoTransition)
      throws Exception {
    Cookie session = signUp("긴휴식전환게스트");
    Long guestId = guestIdOf("긴휴식전환게스트");
    mockMvc.perform(timerSettingsPatch("""
            {"autoTransition":%s}
            """.formatted(autoTransition)).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.autoTransition").value(autoTransition));

    TimerState focus = startTimerAt(session, guestId, Instant.now());
    for (int completed = 1; completed <= 4; completed++) {
      assertThat(focus.phase()).isEqualTo(TimerState.Phase.FOCUS);
      assertThat(focus.completedFocusCount()).isEqualTo(completed - 1);

      boolean fourthFocus = completed == 4;
      TimerState nextBreak = finishAndCheckTransition(guestId, focus, autoTransition);
      assertThat(nextBreak.phase()).as("집중 %d회 완료 후 휴식", completed)
          .isEqualTo(fourthFocus ? TimerState.Phase.LONG_BREAK : TimerState.Phase.SHORT_BREAK);
      assertThat(nextBreak.durationMs()).isEqualTo((fourthFocus ? 15 : 5) * 60_000L);
      assertThat(nextBreak.completedFocusCount()).isEqualTo(completed);

      // 수동 모드에서는 대기 상태를 확인한 뒤 실제 START 요청으로 다음 구간을 시작한다.
      TimerState runningBreak = autoTransition
          ? nextBreak : startTimerAt(session, guestId, focus.endsAt().plusSeconds(30));
      assertThat(runningBreak.completedFocusCount()).isEqualTo(completed);
      TimerState nextFocus = finishAndCheckTransition(guestId, runningBreak, autoTransition);
      assertThat(nextFocus.phase()).isEqualTo(TimerState.Phase.FOCUS);
      assertThat(nextFocus.completedFocusCount()).isEqualTo(fourthFocus ? 0 : completed);
      focus = autoTransition
          ? nextFocus : startTimerAt(session, guestId, runningBreak.endsAt().plusSeconds(30));
    }

    // 긴 휴식 뒤 실제로 한 번 더 집중을 끝내 새 주기의 일반 휴식이 배정되는지 확인한다.
    assertThat(focus.completedFocusCount()).isZero();
    TimerState firstBreakOfNextCycle = finishAndCheckTransition(guestId, focus, autoTransition);
    assertThat(firstBreakOfNextCycle.phase()).isEqualTo(TimerState.Phase.SHORT_BREAK);
    assertThat(firstBreakOfNextCycle.completedFocusCount()).isEqualTo(1);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void skippingFourthFocusStartsLongBreakImmediately(boolean autoTransition) throws Exception {
    String nickname = "네번째집중스킵";
    Cookie session = signUp(nickname);
    Long guestId = guestIdOf(nickname);
    mockMvc.perform(timerSettingsPatch("""
            {"autoTransition":%s}
            """.formatted(autoTransition)).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.autoTransition").value(autoTransition));
    TimerState focus = startFourthFocus(session, guestId, autoTransition);

    Instant skippedAt = focus.runningSince().plusSeconds(10 * 60);
    assertThat(skippedAt).isBefore(focus.endsAt());
    when(timerClock.instant()).thenReturn(skippedAt);
    mockMvc.perform(timerActionRequest("""
            {"action":"SKIP","intervalId":"%s"}
            """.formatted(focus.intervalId())).cookie(session))
        .andExpect(status().isOk());

    TimerState longBreak = timerStore.find(guestId).orElseThrow();
    assertThat(longBreak.phase()).isEqualTo(TimerState.Phase.LONG_BREAK);
    assertThat(longBreak.status()).isEqualTo(TimerState.Status.RUNNING);
    assertThat(longBreak.completedFocusCount()).isEqualTo(4);
    assertThat(longBreak.intervalId()).isNotNull().isNotEqualTo(focus.intervalId());
    assertThat(longBreak.runningSince()).isEqualTo(skippedAt);
    assertThat(longBreak.endsAt()).isEqualTo(skippedAt.plusSeconds(15 * 60));
    verify(publisher).publishRunning(guestId, focus, focus.runningSince(),
        autoTransition ? new TimerNext(TimerState.Phase.LONG_BREAK, 15 * 60_000L) : null);
    verify(publisher).publishRunning(guestId, longBreak, skippedAt,
        autoTransition ? new TimerNext(TimerState.Phase.FOCUS, 25 * 60_000L) : null);
  }

  @Test
  void skippingLongBreakWhileReadyStartsFocusWithResetCount() throws Exception {
    String nickname = "긴휴식대기스킵";
    Cookie session = signUp(nickname);
    Long guestId = guestIdOf(nickname);
    disableAutoTransition(session);
    TimerState focus = startFourthFocus(session, guestId, false);
    TimerState readyBreak = finishAndCheckTransition(guestId, focus, false);
    assertThat(readyBreak.phase()).isEqualTo(TimerState.Phase.LONG_BREAK);
    assertThat(readyBreak.completedFocusCount()).isEqualTo(4);

    Instant skippedAt = focus.endsAt().plusSeconds(30);
    when(timerClock.instant()).thenReturn(skippedAt);
    mockMvc.perform(timerActionRequest("{\"action\":\"SKIP\"}").cookie(session))
        .andExpect(status().isOk());

    TimerState nextFocus = timerStore.find(guestId).orElseThrow();
    assertThat(nextFocus.phase()).isEqualTo(TimerState.Phase.FOCUS);
    assertThat(nextFocus.status()).isEqualTo(TimerState.Status.RUNNING);
    assertThat(nextFocus.completedFocusCount()).isZero();
    assertThat(nextFocus.intervalId()).isNotNull();
    assertThat(nextFocus.runningSince()).isEqualTo(skippedAt);
    verify(publisher).publishRunning(guestId, nextFocus, skippedAt, null);
  }

  @ParameterizedTest
  @EnumSource(value = TimerState.Status.class, names = {"RUNNING", "PAUSED"})
  void skippingActiveLongBreakStartsFocusWithResetCount(TimerState.Status breakStatus)
      throws Exception {
    String nickname = "긴휴식중스킵";
    Cookie session = signUp(nickname);
    Long guestId = guestIdOf(nickname);
    disableAutoTransition(session);
    TimerState fourthFocus = startFourthFocus(session, guestId, false);
    TimerState readyBreak = finishAndCheckTransition(guestId, fourthFocus, false);
    Instant breakStart = fourthFocus.endsAt().plusSeconds(30);
    TimerState runningBreak = startTimerAt(session, guestId, breakStart);
    assertThat(runningBreak.phase()).isEqualTo(TimerState.Phase.LONG_BREAK);

    when(timerClock.instant()).thenReturn(breakStart.plusSeconds(30));
    if (breakStatus == TimerState.Status.PAUSED) {
      mockMvc.perform(timerActionRequest("""
              {"action":"PAUSE","intervalId":"%s"}
              """.formatted(runningBreak.intervalId())).cookie(session))
          .andExpect(status().isOk());
    }
    TimerState activeBreak = timerStore.find(guestId).orElseThrow();
    assertThat(activeBreak.status()).isEqualTo(breakStatus);
    assertThat(activeBreak.completedFocusCount()).isEqualTo(readyBreak.completedFocusCount());

    Instant skippedAt = breakStart.plusSeconds(60);
    when(timerClock.instant()).thenReturn(skippedAt);
    mockMvc.perform(timerActionRequest("""
            {"action":"SKIP","intervalId":"%s"}
            """.formatted(activeBreak.intervalId())).cookie(session))
        .andExpect(status().isOk());

    TimerState nextFocus = timerStore.find(guestId).orElseThrow();
    assertThat(nextFocus.phase()).isEqualTo(TimerState.Phase.FOCUS);
    assertThat(nextFocus.status()).isEqualTo(TimerState.Status.RUNNING);
    assertThat(nextFocus.completedFocusCount()).isZero();
    assertThat(nextFocus.intervalId()).isNotNull().isNotEqualTo(activeBreak.intervalId());
    assertThat(nextFocus.runningSince()).isEqualTo(skippedAt);
    verify(publisher).publishRunning(guestId, nextFocus, skippedAt, null);
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "{}",
      "{\"focusSeconds\":59,\"autoTransition\":true}",
      "{\"focusSeconds\":10801,\"autoTransition\":true}",
      "{\"focusSeconds\":1530.5,\"autoTransition\":true}",
      "{\"shortBreakSeconds\":300.5,\"autoTransition\":true}",
      "{\"longBreakSeconds\":900.5,\"autoTransition\":true}",
      "{\"focusSeconds\":\"1500\",\"autoTransition\":true}"
  })
  void invalidTimerSettingsPatchKeepsStoredSettings(String body) throws Exception {
    Cookie session = signUp("잘못된타이머설정");

    mockMvc.perform(timerSettingsPatch(body).cookie(session))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(400));

    expectTimerSettings(session, 1500, 300, 900, true);
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "{\"shortBreakSeconds\":901,\"autoTransition\":true}",
      "{\"focusSeconds\":899,\"autoTransition\":true}"
  })
  void timerSettingsPatchValidatesTheMergedDurations(String body) throws Exception {
    Cookie session = signUp("타이머조합검증");

    mockMvc.perform(timerSettingsPatch(body).cookie(session))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value(ErrorCode.INVALID_TIMER_SETTINGS.getMessage()));

    expectTimerSettings(session, 1500, 300, 900, true);
  }

  @Test
  void timerSettingsPatchRequiresGuestCookie() throws Exception {
    expectUnauthorized(timerSettingsPatch("{\"autoTransition\":true}"), ErrorCode.UNAUTHORIZED);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "\u3000"})
  void signupStillDefaultsBlankNicknames(String nickname) throws Exception {
    signUp(nickname);
    assertThat(guestIdOf("까공이")).isNotNull();
  }

  @Test
  void signupCookieRestoresTheSameGuestAndRenewsTheVisit() throws Exception {
    Cookie session = signUp("재방문게스트");
    Long guestId = guestIdOf("재방문게스트");
    signUp("다른게스트");
    Long otherGuestId = guestIdOf("다른게스트");
    LocalDateTime previousVisit = LocalDateTime.now().minusDays(10).withNano(0);
    jdbcTemplate.update("update guest set last_seen_at = ?, expires_at = ? where guest_id = ?",
        previousVisit, previousVisit.plusDays(30), guestId);
    jdbcTemplate.update("""
        update guest_setting
        set focus_seconds = 2700, short_break_seconds = 480, long_break_seconds = 1200,
            auto_transition = true, share_current_task = false
        where guest_id = ?
        """, guestId);
    Visit otherGuestVisit = visitOf(otherGuestId);

    Instant requestStartedAt = Instant.now();
    var response = mockMvc.perform(post(ME_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.guestProfile.nickname").value("재방문게스트"))
        .andExpect(jsonPath("$.data.guestProfile.characterType").value("Default_Male"))
        .andExpect(jsonPath("$.data.guestProfile.drinkType").value("Americano_ICE"))
        .andExpect(jsonPath("$.data.guestSettings.focusSeconds").value(2700))
        .andExpect(jsonPath("$.data.guestSettings.shortBreakSeconds").value(480))
        .andExpect(jsonPath("$.data.guestSettings.longBreakSeconds").value(1200))
        .andExpect(jsonPath("$.data.guestSettings.autoTransition").value(true))
        .andExpect(jsonPath("$.data.guestSettings.shareCurrentTask").value(false))
        .andExpect(cookie().value(COOKIE_NAME, session.getValue()))
        .andReturn().getResponse();
    Instant requestCompletedAt = Instant.now();
    Visit renewed = visitOf(guestId);
    assertThat(renewed.lastSeenAt()).isAfter(previousVisit);
    assertThat(renewed.expiresAt()).isEqualTo(renewed.lastSeenAt().plusDays(30));
    assertRenewedCookieMaxAge(response.getCookie(COOKIE_NAME), renewed.expiresAt(),
        requestStartedAt, requestCompletedAt);

    mockMvc.perform(post(ME_URL).secure(true).cookie(session)
            .param("guestId", otherGuestId.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.guestProfile.nickname").value("재방문게스트"))
        .andExpect(jsonPath("$.data.guestSettings.focusSeconds").value(2700))
        .andExpect(cookie().value(COOKIE_NAME, session.getValue()));

    assertThat(guestIdOf("재방문게스트")).isEqualTo(guestId);
    assertThat(visitOf(otherGuestId)).isEqualTo(otherGuestVisit);
    assertThat(jdbcTemplate.queryForObject("select count(*) from guest", Long.class)).isEqualTo(2L);
  }

  @Test
  void preservesLongerAdminRetentionWhenRenewingVisitAndCookie() throws Exception {
    Cookie session = signUp("보관기한연장");
    Long guestId = guestIdOf("보관기한연장");
    LocalDateTime previousVisit = LocalDateTime.now().minusDays(10).withNano(0);
    jdbcTemplate.update("update guest set last_seen_at = ?, expires_at = ? where guest_id = ?",
        previousVisit, previousVisit.plusDays(30), guestId);

    // 관리자 연장 트랜잭션을 먼저 커밋하고 가입 때 받은 쿠키로 재방문한다.
    LocalDateTime extendedExpiresAt = previousVisit.plusDays(60);
    guestRetentionService.extendRetention(1L, OperatorRole.ADMIN, guestId, extendedExpiresAt,
        "보관 기한 연장");

    Instant requestStartedAt = Instant.now();
    var response = mockMvc.perform(post(ME_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.guestProfile.nickname").value("보관기한연장"))
        .andExpect(cookie().value(COOKIE_NAME, session.getValue()))
        .andReturn().getResponse();
    Instant requestCompletedAt = Instant.now();

    Visit renewed = visitOf(guestId);
    assertThat(renewed.lastSeenAt()).isAfter(previousVisit);
    assertThat(renewed.expiresAt()).isEqualTo(extendedExpiresAt)
        .isAfter(renewed.lastSeenAt().plusDays(30));
    assertRenewedCookieMaxAge(response.getCookie(COOKIE_NAME), extendedExpiresAt,
        requestStartedAt, requestCompletedAt);
  }

  @Test
  void rejectsGuestThatExpiresAfterAuthenticationWithoutRefreshingCookie() throws Exception {
    Cookie session = signUp("인증후만료");
    Long guestId = guestIdOf("인증후만료");
    Visit originalVisit = visitOf(guestId);
    LocalDateTime expiredAt = LocalDateTime.now().minusSeconds(1).withNano(0);
    changeGuestAfterAuthentication(session, authenticatedId -> assertThat(jdbcTemplate.update(
        "update guest set expires_at = ? where guest_id = ?", expiredAt, authenticatedId))
        .isEqualTo(1));

    expectUnauthorized(post(ME_URL).secure(true).cookie(session), ErrorCode.EXPIRED_TOKEN);

    assertThat(visitOf(guestId)).isEqualTo(new Visit(originalVisit.lastSeenAt(), expiredAt));
  }

  @Test
  void rejectsSessionRevokedAfterAuthenticationWithoutRenewingVisit() throws Exception {
    Cookie session = signUp("인증후폐기");
    Long guestId = guestIdOf("인증후폐기");
    Visit originalVisit = visitOf(guestId);
    changeGuestAfterAuthentication(session, authenticatedId -> assertThat(jdbcTemplate.update(
        "UPDATE guest_session SET revoked_at = CURRENT_TIMESTAMP WHERE guest_id = ?", authenticatedId))
        .isEqualTo(1));

    expectUnauthorized(post(ME_URL).secure(true).cookie(session), ErrorCode.EXPIRED_TOKEN);

    assertThat(visitOf(guestId)).isEqualTo(originalVisit);
  }

  @Test
  void rejectsGuestThatIsDeletedAfterAuthenticationWithoutRefreshingCookie() throws Exception {
    Cookie session = signUp("인증후삭제");
    Long guestId = guestIdOf("인증후삭제");
    changeGuestAfterAuthentication(session, authenticatedId -> {
      jdbcTemplate.update("delete from guest_setting where guest_id = ?", authenticatedId);
      assertThat(jdbcTemplate.update("delete from guest where guest_id = ?", authenticatedId))
          .isEqualTo(1);
    });

    expectUnauthorized(post(ME_URL).secure(true).cookie(session), ErrorCode.EXPIRED_TOKEN);

    assertThat(jdbcTemplate.queryForObject("select count(*) from guest where guest_id = ?",
        Long.class, guestId)).isZero();
  }

  @Test
  void rejectsGuestDeletedDuringAuthenticationWithoutRecreatingVisit() throws Exception {
    Cookie session = signUp("인증중삭제");
    Long guestId = guestIdOf("인증중삭제");
    mockMvc.perform(get(ROOM_MEMBERSHIP_URL).secure(true).cookie(session))
        .andExpect(status().isOk());
    assertThat(focusSummaryService.getVisitFocusSnapshot(guestId).visitStartedAt()).isNotNull();

    TransactionTemplate deletion = new TransactionTemplate(transactionManager);
    deletion.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    Thread requestThread = Thread.currentThread();
    AtomicBoolean deleteAfterLookup = new AtomicBoolean(true);
    doAnswer(invocation -> {
      if (Thread.currentThread() == requestThread && deleteAfterLookup.getAndSet(false)) {
        // 인증 조회가 끝나고 방문 시각을 기록하기 직전에 별도 트랜잭션으로 삭제를 커밋한다.
        deletion.executeWithoutResult(status -> {
          // Hibernate가 생성한 H2 FK에는 CASCADE가 없어 설정 행을 같은 트랜잭션에서 지운다.
          jdbcTemplate.update("delete from guest_setting where guest_id = ?", guestId);
          assertThat(guestDeletionService.deleteGuest(guestId)).isTrue();
        });
      }
      return Instant.now();
    }).when(timerClock).instant();

    expectUnauthorized(get(ROOM_MEMBERSHIP_URL).secure(true).cookie(session), ErrorCode.UNAUTHORIZED);

    assertThat(deleteAfterLookup).isFalse();
    assertThat(focusSummaryService.getVisitFocusSnapshot(guestId).visitStartedAt()).isNull();
  }

  @Test
  void missingCookieReturnsUnauthorized() throws Exception {
    expectUnauthorized(post(ME_URL).secure(true), ErrorCode.UNAUTHORIZED);
  }

  @Test
  void deletesOnlyAuthenticatedGuestAndExpiresCookieAfterCommit() throws Exception {
    Cookie session = signUp("자료삭제요청");
    Long guestId = guestIdOf("자료삭제요청");
    Cookie otherSession = signUp("다른게스트");
    Long otherGuestId = guestIdOf("다른게스트");

    // Hibernate가 만든 H2 FK는 CASCADE를 적용하지 않으므로 본인 설정 행을 먼저 비운다.
    assertThat(jdbcTemplate.update("delete from guest_setting where guest_id = ?", guestId))
        .isEqualTo(1);

    mockMvc.perform(delete(ME_URL).secure(true).cookie(session)
            .param("guestId", otherGuestId.toString()))
        .andExpect(status().isNoContent())
        .andExpect(content().string(""))
        .andExpect(cookie().value(COOKIE_NAME, ""))
        .andExpect(cookie().maxAge(COOKIE_NAME, 0))
        .andExpect(cookie().path(COOKIE_NAME, "/"))
        .andExpect(cookie().httpOnly(COOKIE_NAME, true))
        .andExpect(cookie().secure(COOKIE_NAME, true));

    assertThat(jdbcTemplate.queryForList("select guest_id from guest", Long.class))
        .containsExactly(otherGuestId);
    mockMvc.perform(post(ME_URL).secure(true).cookie(otherSession))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.guestProfile.nickname").value("다른게스트"));
    expectUnauthorized(delete(ME_URL).secure(true).cookie(session), ErrorCode.UNAUTHORIZED);
    expectUnauthorized(post(ME_URL).secure(true).cookie(session), ErrorCode.UNAUTHORIZED);
  }

  @Test
  void deleteGuestRequiresCookie() throws Exception {
    signUp("쿠키없는삭제");
    Long guestId = guestIdOf("쿠키없는삭제");

    expectUnauthorized(delete(ME_URL).secure(true).param("guestId", guestId.toString()),
        ErrorCode.UNAUTHORIZED);

    assertThat(guestIdOf("쿠키없는삭제")).isEqualTo(guestId);
  }

  @Test
  void deleteCommitFailureKeepsGuestAndDoesNotExpireCookie() throws Exception {
    Cookie session = signUp("삭제커밋실패");
    Long guestId = guestIdOf("삭제커밋실패");
    jdbcTemplate.update("delete from guest_setting where guest_id = ?", guestId);

    var commitFailure = new DataAccessResourceFailureException("삭제 커밋 실패");
    ApplicationListener<ApplicationEvent> failDeleteCommit = event -> {
      if (event instanceof PayloadApplicationEvent<?> payload
          && payload.getPayload() instanceof GuestDeleted deleted && deleted.guestId() == guestId) {
        // 실제 삭제문이 끝난 뒤 커밋 직전에 실패시켜 전체 삭제를 롤백한다.
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
          @Override
          public void beforeCommit(boolean readOnly) {
            throw commitFailure;
          }
        });
      }
    };
    applicationContext.addApplicationListener(failDeleteCommit);
    try {
      mockMvc.perform(delete(ME_URL).secure(true).cookie(session))
          .andExpect(status().isInternalServerError())
          .andExpect(jsonPath("$.code").value(500))
          .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
          .andExpect(result -> assertThat(result.getResolvedException()).isSameAs(commitFailure));
    } finally {
      applicationContext.removeApplicationListener(failDeleteCommit);
    }

    assertThat(guestIdOf("삭제커밋실패")).isEqualTo(guestId);
    mockMvc.perform(get(FOCUS_SUMMARY_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todayFocusMs").value(0));
  }

  @Test
  void focusSummaryRequiresGuestCookie() throws Exception {
    expectUnauthorized(get(FOCUS_SUMMARY_URL).secure(true), ErrorCode.UNAUTHORIZED);
  }

  @ParameterizedTest
  @ValueSource(strings = {FOCUS_SUMMARY_URL, SOUND_SETTINGS_URL, TIMER_URL})
  void protectedHeadRequiresGuestCookie(String url) throws Exception {
    mockMvc.perform(head(url).secure(true))
        .andExpect(status().isUnauthorized());
  }

  @ParameterizedTest
  @ValueSource(strings = {FOCUS_SUMMARY_URL, SOUND_SETTINGS_URL, TIMER_URL})
  void protectedHeadAcceptsValidGuestCookie(String url) throws Exception {
    Cookie session = signUp("HEAD조회게스트");

    mockMvc.perform(head(url).secure(true).cookie(session))
        .andExpect(status().isOk());
  }

  @Test
  void pausingTwoFocusRunsSettlesNinetySeconds() throws Exception {
    String nickname = "일시정지정산";
    Cookie session = signUp(nickname);
    Long guestId = guestIdOf(nickname);
    Instant startedAt = focusStartNextDay();
    TimerState running = startTimerAt(session, guestId, startedAt);

    when(timerClock.instant()).thenReturn(startedAt.plusSeconds(45));
    mockMvc.perform(focusActionRequest(TimerAction.PAUSE, running.intervalId()).cookie(session))
        .andExpect(status().isOk());
    expectFocusTotals(session, 45_000);

    Instant resumedAt = startedAt.plusSeconds(120);
    when(timerClock.instant()).thenReturn(resumedAt);
    mockMvc.perform(focusActionRequest(TimerAction.RESUME, running.intervalId()).cookie(session))
        .andExpect(status().isOk());

    when(timerClock.instant()).thenReturn(resumedAt.plusSeconds(45));
    mockMvc.perform(focusActionRequest(TimerAction.PAUSE, running.intervalId()).cookie(session))
        .andExpect(status().isOk());
    expectFocusTotals(session, 90_000);

    when(timerClock.instant()).thenReturn(resumedAt.plusSeconds(60));
    mockMvc.perform(focusActionRequest(TimerAction.PAUSE, running.intervalId()).cookie(session))
        .andExpect(status().isOk());
    expectFocusTotals(session, 90_000);
  }

  @ParameterizedTest
  @EnumSource(value = TimerAction.class, names = {"STOP", "SKIP"})
  void endingFocusManuallySettlesOnlyTheRemainingTime(TimerAction action) throws Exception {
    String nickname = "수동종료정산";
    Cookie session = signUp(nickname);
    Long guestId = guestIdOf(nickname);
    Instant startedAt = focusStartNextDay();
    TimerState running = startTimerAt(session, guestId, startedAt);

    when(timerClock.instant()).thenReturn(startedAt.plusSeconds(20));
    focusSettlementScheduler.settleRunningFocus();

    when(timerClock.instant()).thenReturn(startedAt.plusSeconds(45));
    expectFocusTotals(session, 45_000);
    mockMvc.perform(focusActionRequest(action, running.intervalId()).cookie(session))
        .andExpect(status().isOk());
    expectFocusTotals(session, 45_000);

    when(timerClock.instant()).thenReturn(startedAt.plusSeconds(75));
    mockMvc.perform(focusActionRequest(action, running.intervalId()).cookie(session))
        .andExpect(status().isConflict());
    expectFocusTotals(session, 45_000);
  }

  @Test
  void naturalEndSettlesUpToTheScheduledEndOnlyOnce() throws Exception {
    String nickname = "자연종료정산";
    Cookie session = signUp(nickname);
    Long guestId = guestIdOf(nickname);
    expectTimerSettings(session, 1500, 300, 900, true);
    TimerState running = startTimerAt(session, guestId, focusStartNextDay());

    when(timerClock.instant()).thenReturn(running.endsAt().minusSeconds(25));
    focusSettlementScheduler.settleRunningFocus();

    when(timerClock.instant()).thenReturn(running.endsAt().plusSeconds(10));
    taskService.finishIfDue(guestId, running.intervalId(), running.endsAt());
    TimerState shortBreak = timerStore.find(guestId).orElseThrow();
    assertThat(shortBreak.phase()).isEqualTo(TimerState.Phase.SHORT_BREAK);
    assertThat(shortBreak.status()).isEqualTo(TimerState.Status.RUNNING);
    assertThat(shortBreak.runningSince()).isEqualTo(running.endsAt());
    expectFocusTotals(session, 25 * 60_000);

    taskService.finishIfDue(guestId, running.intervalId(), running.endsAt());
    expectFocusTotals(session, 25 * 60_000);
  }

  @Test
  void focusSummaryReturnsTodayAndVisitTotalsForFocusAcrossMidnight() throws Exception {
    String nickname = "집중누적게스트";
    Cookie session = signUp(nickname);
    Long guestId = guestIdOf(nickname);

    // 서울 기준 8월 1일 23:50부터 8월 2일 00:15까지 실행된 집중을 준비한다.
    Instant startedAt = Instant.parse("2026-08-01T14:50:00Z");
    long durationMs = 25 * 60_000L;
    Instant endsAt = startedAt.plusMillis(durationMs);
    timerStore.update(guestId, current -> new TimerState(UUID.randomUUID(),
        TimerState.Phase.FOCUS, TimerState.Status.RUNNING, durationMs,
        startedAt, endsAt, null, DEFAULT_DURATIONS, 0));
    when(timerClock.instant()).thenReturn(endsAt);

    mockMvc.perform(get(FOCUS_SUMMARY_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.focusDate").value("2026-08-02"))
        .andExpect(jsonPath("$.data.todayFocusMs").value(15 * 60_000))
        .andExpect(jsonPath("$.data.visitFocusMs").value(25 * 60_000));
  }

  @Test
  void focusHistoryCombinesSavedPendingAndLiveFocusAcrossSeoulMidnight() throws Exception {
    String nickname = "집중내역게스트";
    Cookie session = signUp(nickname);
    long guestId = guestIdOf(nickname);
    signUp("타인집중내역");
    long otherId = guestIdOf("타인집중내역");
    String historyUrl = "/api/v1/guests/me/focus-history";
    Instant startedAt = Instant.parse("2026-08-01T14:50:00Z");
    Instant midnight = startedAt.plusSeconds(600);
    Instant now = midnight.plusSeconds(300);
    long durationMs = 25 * 60_000L;
    LocalDate augustFirst = LocalDate.of(2026, 8, 1);
    String insertFocus = """
        insert into daily_focus (guest_id, focus_date, total_focus_ms, created_at, last_modified_at)
        values (?, ?, ?, current_timestamp, current_timestamp)
        """;
    jdbcTemplate.update(insertFocus, guestId, augustFirst.minusDays(6), 70_000L);
    jdbcTemplate.update(insertFocus, guestId, augustFirst, 120_000L);
    jdbcTemplate.update(insertFocus, otherId, augustFirst, 90_000L);

    when(timerClock.instant()).thenReturn(now);
    timerStore.update(guestId, current -> new TimerState(UUID.randomUUID(),
        TimerState.Phase.FOCUS, TimerState.Status.RUNNING, durationMs,
        startedAt, startedAt.plusMillis(durationMs), null, DEFAULT_DURATIONS, 0));
    focusSettlementService.settle(guestId, midnight);

    mockMvc.perform(get(historyUrl).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.from").value("2026-07-27"))
        .andExpect(jsonPath("$.data.to").value("2026-08-02"))
        .andExpect(jsonPath("$.data.dailyFocus.length()").value(7))
        .andExpect(jsonPath("$.data.dailyFocus[0].focusMs").value(0))
        .andExpect(jsonPath("$.data.dailyFocus[5].focusMs").value(720_000))
        .andExpect(jsonPath("$.data.dailyFocus[6].focusMs").value(300_000))
        .andExpect(jsonPath("$.data.previousDayFocusMs").value(70_000))
        .andExpect(jsonPath("$.data.periodTotalMs").value(1_020_000))
        .andExpect(jsonPath("$.data.dailyAverageMs").value(145_714));

    // 저장 트랜잭션이 먼저 커밋되고 캐시 차감이 늦어져도 같은 날짜를 중복 합산하지 않는다.
    var snapshot = visitStore.selectPersistItems(new DailyFocusId(guestId, augustFirst)).orElseThrow();
    jdbcTemplate.update("update daily_focus set total_focus_ms = ? where guest_id = ? and focus_date = ?",
        snapshot.queryRow().totalMs(), guestId, augustFirst);
    mockMvc.perform(get(historyUrl).secure(true).cookie(session)
            .param("from", "2026-08-01").param("to", "2026-08-01"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.periodTotalMs").value(720_000));

    mockMvc.perform(head(historyUrl).secure(true)).andExpect(status().isUnauthorized());
    mockMvc.perform(get(historyUrl).secure(true).cookie(session).param("from", "2026-07-01"))
        .andExpect(status().isBadRequest());
    mockMvc.perform(get(historyUrl).secure(true).cookie(session)
            .param("from", "2026-06-01").param("to", "2026-08-02"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void focusSummaryShowsDiscardedFocusOnlyForAffectedGuestUntilSeoulMidnight() throws Exception {
    String nickname = "당일집중누락";
    Cookie session = signUp(nickname);
    Cookie otherSession = signUp("다른집중게스트");
    Long guestId = guestIdOf(nickname);
    var seoulOffset = FOCUS_SUMMARY_QUERY_TIME.getOffset();
    LocalDate focusDate = LocalDate.now(seoulOffset).plusDays(1);
    Instant midnight = focusDate.plusDays(1).atStartOfDay().toInstant(seoulOffset);
    Instant discardedAt = midnight.minusSeconds(1);
    TimerState running = startTimerAt(session, guestId, discardedAt.minusSeconds(45));

    when(timerClock.instant()).thenReturn(discardedAt);
    mockMvc.perform(focusActionRequest(TimerAction.PAUSE, running.intervalId()).cookie(session))
        .andExpect(status().isOk());
    mockMvc.perform(get(FOCUS_SUMMARY_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todayFocusMs").value(45_000))
        .andExpect(jsonPath("$.data.todayFocusMayBeIncomplete").value(false));

    visitStore.recordNonRetryableFailure(new DailyFocusId(guestId, focusDate),
        OptionalLong.of(45_000L));

    mockMvc.perform(get(FOCUS_SUMMARY_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.focusDate").value(focusDate.toString()))
        .andExpect(jsonPath("$.data.todayFocusMs").value(0))
        .andExpect(jsonPath("$.data.visitFocusMs").value(45_000))
        .andExpect(jsonPath("$.data.todayFocusMayBeIncomplete").value(true));
    mockMvc.perform(get(FOCUS_SUMMARY_URL).secure(true).cookie(otherSession))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todayFocusMayBeIncomplete").value(false));
    mockMvc.perform(focusActionRequest(TimerAction.RESUME, running.intervalId()).cookie(session))
        .andExpect(status().isOk());

    when(timerClock.instant()).thenReturn(midnight);
    mockMvc.perform(get(FOCUS_SUMMARY_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.focusDate").value(focusDate.plusDays(1).toString()))
        .andExpect(jsonPath("$.data.todayFocusMayBeIncomplete").value(false));
  }

  @ParameterizedTest
  @CsvSource({"SHORT_BREAK, RUNNING", "LONG_BREAK, RUNNING", "FOCUS, PAUSED", "FOCUS, READY"})
  void focusSummaryReturnsStoredTotalsOutsideRunningFocus(
      TimerState.Phase phase, TimerState.Status status) throws Exception {
    String nickname = "집중조회게스트";
    Cookie session = signUp(nickname);
    Long guestId = guestIdOf(nickname);
    Instant now = FOCUS_SUMMARY_QUERY_TIME.toInstant();
    when(timerClock.instant()).thenReturn(now);

    int storedFocusMs = 12 * 60_000;
    jdbcTemplate.update("""
        insert into daily_focus (guest_id, focus_date, total_focus_ms, created_at, last_modified_at)
        values (?, ?, ?, current_timestamp, current_timestamp)
        """, guestId, FOCUS_SUMMARY_QUERY_TIME.toLocalDate(), storedFocusMs);

    long durationMs = DEFAULT_DURATIONS.durationMs(phase);
    long elapsedMs = 30_000L;
    UUID intervalId = status == TimerState.Status.READY ? null : UUID.randomUUID();
    Instant runningSince = status == TimerState.Status.RUNNING ? now.minusMillis(elapsedMs) : null;
    Instant endsAt = runningSince == null ? null : runningSince.plusMillis(durationMs);
    Long pausedRemainingMs = status == TimerState.Status.PAUSED ? durationMs - elapsedMs : null;
    timerStore.update(guestId, current -> new TimerState(intervalId, phase, status, durationMs,
        runningSince, endsAt, pausedRemainingMs, DEFAULT_DURATIONS, 0));

    mockMvc.perform(get(FOCUS_SUMMARY_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todayFocusMs").value(storedFocusMs))
        .andExpect(jsonPath("$.data.visitFocusMs").value(0));
  }

  @Test
  void focusSummaryReturnsZeroWhenDailyFocusRowIsMissing() throws Exception {
    String nickname = "집중기록없음";
    Cookie session = signUp(nickname);
    Long guestId = guestIdOf(nickname);
    when(timerClock.instant()).thenReturn(FOCUS_SUMMARY_QUERY_TIME.toInstant());

    mockMvc.perform(get(FOCUS_SUMMARY_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todayFocusMs").value(0))
        .andExpect(jsonPath("$.data.visitFocusMs").value(0))
        .andExpect(jsonPath("$.data.todayFocusMayBeIncomplete").value(false));

    verify(dailyFocusRepository).findTotalMsForGuest(guestId, FOCUS_SUMMARY_QUERY_TIME.toLocalDate());
  }

  @Test
  void focusSummaryReturnsServerErrorWhenDailyFocusLookupFails() throws Exception {
    String nickname = "집중조회장애";
    Cookie session = signUp(nickname);
    Long guestId = guestIdOf(nickname);
    when(timerClock.instant()).thenReturn(FOCUS_SUMMARY_QUERY_TIME.toInstant());

    LocalDate focusDate = FOCUS_SUMMARY_QUERY_TIME.toLocalDate();
    doThrow(new DataAccessResourceFailureException("일별 집중시간 조회 실패"))
        .when(dailyFocusRepository).findTotalMsForGuest(guestId, focusDate);

    mockMvc.perform(get(FOCUS_SUMMARY_URL).secure(true).cookie(session))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.code").value(500))
        .andExpect(jsonPath("$.message").value(ErrorCode.INTERNAL_SERVER_ERROR.getMessage()))
        .andExpect(jsonPath("$.data").doesNotExist());

    verify(dailyFocusRepository).findTotalMsForGuest(guestId, focusDate);
  }

  @Test
  void alteredCookieIsRejectedWithoutRenewingTheVisit() throws Exception {
    Cookie session = signUp("변조검증게스트");
    Long guestId = guestIdOf("변조검증게스트");
    Visit previousVisit = visitOf(guestId);
    String token = session.getValue();
    char replacement = token.charAt(0) == '0' ? '1' : '0';
    Cookie alteredSession = new Cookie(COOKIE_NAME, replacement + token.substring(1));

    expectUnauthorized(post(ME_URL).secure(true).cookie(alteredSession), ErrorCode.UNAUTHORIZED);

    assertThat(visitOf(guestId)).isEqualTo(previousVisit);
  }

  @Test
  void expiredCookieIsRejectedWithoutRenewingTheVisit() throws Exception {
    Cookie session = signUp("만료검증게스트");
    Long guestId = guestIdOf("만료검증게스트");
    LocalDateTime expiredAt = LocalDateTime.now().minusDays(1).withNano(0);
    jdbcTemplate.update("update guest set last_seen_at = ?, expires_at = ? where guest_id = ?",
        expiredAt.minusDays(30), expiredAt, guestId);
    Visit previousVisit = visitOf(guestId);

    expectUnauthorized(post(ME_URL).secure(true).cookie(session), ErrorCode.EXPIRED_TOKEN);

    assertThat(visitOf(guestId)).isEqualTo(previousVisit);
  }

  @Test
  void signupRemainsPublicWithAnInvalidCookie() throws Exception {
    mockMvc.perform(signupRequest("처음게스트").cookie(new Cookie(COOKIE_NAME, "invalid")))
        .andExpect(status().isNoContent())
        .andExpect(cookie().exists(COOKIE_NAME));
  }

  private TimerState startFourthFocus(Cookie session, Long guestId, boolean autoTransition)
      throws Exception {
    TimerState focus = startTimerAt(session, guestId, Instant.now());
    for (int completed = 1; completed <= 3; completed++) {
      TimerState nextBreak = finishAndCheckTransition(guestId, focus, autoTransition);
      TimerState runningBreak = autoTransition
          ? nextBreak : startTimerAt(session, guestId, focus.endsAt().plusSeconds(30));
      TimerState nextFocus = finishAndCheckTransition(guestId, runningBreak, autoTransition);
      focus = autoTransition
          ? nextFocus : startTimerAt(session, guestId, runningBreak.endsAt().plusSeconds(30));
    }
    assertThat(focus.phase()).isEqualTo(TimerState.Phase.FOCUS);
    assertThat(focus.completedFocusCount()).isEqualTo(3);
    return focus;
  }

  private TimerState startTimerAt(Cookie session, Long guestId, Instant startedAt) throws Exception {
    when(timerClock.instant()).thenReturn(startedAt);
    mockMvc.perform(timerActionRequest("{\"action\":\"START\"}").cookie(session))
        .andExpect(status().isOk());
    TimerState running = timerStore.find(guestId).orElseThrow();
    assertThat(running.status()).isEqualTo(TimerState.Status.RUNNING);
    assertThat(running.runningSince()).isEqualTo(startedAt);
    return running;
  }

  private TimerState finishAndCheckTransition(Long guestId, TimerState running,
      boolean autoTransition) {
    when(timerClock.instant()).thenReturn(running.endsAt());
    taskService.finishIfDue(guestId, running.intervalId(), running.endsAt());
    TimerState next = timerStore.find(guestId).orElseThrow();
    if (autoTransition) {
      assertThat(next.status()).isEqualTo(TimerState.Status.RUNNING);
      assertThat(next.intervalId()).isNotNull().isNotEqualTo(running.intervalId());
      assertThat(next.runningSince()).isEqualTo(running.endsAt());
      assertThat(next.endsAt()).isEqualTo(running.endsAt().plusMillis(next.durationMs()));
    } else {
      assertThat(next.status()).isEqualTo(TimerState.Status.READY);
      assertThat(next.intervalId()).isNull();
      assertThat(next.endsAt()).isNull();
    }
    return next;
  }

  private TimerState storeExpiredFocus(Long guestId) {
    Instant endsAt = Instant.now().minusSeconds(60);
    long durationMs = 25 * 60_000L;
    // 종료 예약 작업이 실행되기 전의 만료 상태를 재현한다.
    return timerStore.update(guestId, current -> new TimerState(UUID.randomUUID(),
        TimerState.Phase.FOCUS, TimerState.Status.RUNNING, durationMs,
        endsAt.minusMillis(durationMs), endsAt, null, DEFAULT_DURATIONS, 0));
  }

  private MockHttpServletRequestBuilder timerActionRequest(String body) {
    return post(TIMER_ACTIONS_URL).secure(true).contentType(MediaType.APPLICATION_JSON).content(body);
  }

  private MockHttpServletRequestBuilder focusActionRequest(TimerAction action, UUID intervalId) {
    return timerActionRequest("""
        {"action":"%s","intervalId":"%s"}
        """.formatted(action, intervalId));
  }

  private static Instant focusStartNextDay() {
    // 실제 종료 예약은 미래로 두고, 테스트 중에는 주입한 Clock으로 실행 시간을 이동시킨다.
    var offset = FOCUS_SUMMARY_QUERY_TIME.getOffset();
    return LocalDate.now(offset).plusDays(1).atTime(12, 0).toInstant(offset);
  }

  private void expectFocusTotals(Cookie session, int expectedMs) throws Exception {
    mockMvc.perform(get(FOCUS_SUMMARY_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.todayFocusMs").value(expectedMs))
        .andExpect(jsonPath("$.data.visitFocusMs").value(expectedMs));
  }

  private MockHttpServletRequestBuilder profilePatch(String body) {
    return patch(PROFILE_URL).secure(true).contentType(MediaType.APPLICATION_JSON).content(body);
  }

  private MockHttpServletRequestBuilder timerSettingsPatch(String body) {
    return patch(TIMER_SETTINGS_URL).secure(true).contentType(MediaType.APPLICATION_JSON).content(body);
  }

  private void disableAutoTransition(Cookie session) throws Exception {
    mockMvc.perform(timerSettingsPatch("{\"autoTransition\":false}").cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.autoTransition").value(false));
  }

  private void expectTimerSettings(Cookie session, int focus, int shortBreak, int longBreak,
      boolean autoTransition) throws Exception {
    mockMvc.perform(post(ME_URL).secure(true).cookie(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.guestSettings.focusSeconds").value(focus))
        .andExpect(jsonPath("$.data.guestSettings.shortBreakSeconds").value(shortBreak))
        .andExpect(jsonPath("$.data.guestSettings.longBreakSeconds").value(longBreak))
        .andExpect(jsonPath("$.data.guestSettings.autoTransition").value(autoTransition));
  }

  private Cookie signUp(String nickname) throws Exception {
    return mockMvc.perform(signupRequest(nickname))
        .andExpect(status().isNoContent())
        .andExpect(cookie().exists(COOKIE_NAME))
        .andReturn().getResponse().getCookie(COOKIE_NAME);
  }

  private MockHttpServletRequestBuilder signupRequest(String nickname) {
    return post(SIGNUP_URL).secure(true)
        .contentType(MediaType.APPLICATION_JSON)
        .content("""
            {"nickname":"%s"}
            """.formatted(nickname));
  }

  private void assertRenewedCookieMaxAge(Cookie cookie, LocalDateTime expiresAt,
      Instant requestStartedAt, Instant requestCompletedAt) {
    // 헤더가 만들어진 시각은 요청 시작과 완료 사이이므로 두 경계의 남은 초를 비교한다.
    Instant expiration = expiresAt.atZone(ZoneId.systemDefault()).toInstant();
    long maxAge = cookie.getMaxAge();
    assertThat(maxAge).isBetween(Duration.between(requestCompletedAt, expiration).getSeconds(),
        Duration.between(requestStartedAt, expiration).getSeconds());
  }

  private void changeGuestAfterAuthentication(Cookie session, Consumer<Long> change) {
    doAnswer(invocation -> {
      // 실제 쿠키 인증에 성공한 직후, 재방문 갱신이 시작되기 전에 DB 상태를 변경한다.
      Long guestId = (Long) invocation.callRealMethod();
      change.accept(guestId);
      return guestId;
    }).when(authService).validateHttpSession(session.getValue());
  }

  private void expectUnauthorized(MockHttpServletRequestBuilder request, ErrorCode errorCode)
      throws Exception {
    mockMvc.perform(request)
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value(401))
        .andExpect(jsonPath("$.message").value(errorCode.getMessage()))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
        .andExpect(cookie().doesNotExist(COOKIE_NAME));
  }

  private Long guestIdOf(String nickname) {
    return jdbcTemplate.queryForObject("select guest_id from guest where nickname = ?",
        Long.class, nickname);
  }

  private Visit visitOf(Long guestId) {
    return jdbcTemplate.queryForObject("select last_seen_at, expires_at from guest where guest_id = ?",
        (rs, rowNum) -> new Visit(rs.getObject("last_seen_at", LocalDateTime.class),
            rs.getObject("expires_at", LocalDateTime.class)), guestId);
  }

  private record Visit(LocalDateTime lastSeenAt, LocalDateTime expiresAt) {
  }
}
