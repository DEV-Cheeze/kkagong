package kkagong.be.domain.room.controller;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.longThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import kkagong.be.domain.guest.entity.id.DailyFocusId;
import kkagong.be.domain.guest.service.FocusSettlementService;
import kkagong.be.domain.guest.service.InMemoryVisitStore;
import kkagong.be.domain.room.service.RoomService;
import kkagong.be.domain.timer.entity.TimerDurations;
import kkagong.be.domain.timer.entity.TimerState;
import kkagong.be.domain.timer.service.InMemoryTimerStore;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.room.Room;
import kkagong.be.global.room.RoomFactory;
import kkagong.be.global.room.RoomManager;
import kkagong.be.global.room.RoomParticipant;
import kkagong.be.global.room.RoomSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.simp.user.SimpUser;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.show-sql=false",
    "spring.flyway.enabled=false"
})
@AutoConfigureTestDatabase(replace = Replace.ANY)
@ActiveProfiles("test")
@Import(RoomStompIntegrationTest.FixedClockConfig.class)
class RoomStompIntegrationTest {

  private static final String JOIN_DESTINATION = "/app/rooms/join";
  private static final String ASSIGNMENT_SUBSCRIPTION = "/user/queue/room-assigned";
  private static final String MEMBERSHIP_SUBSCRIPTION = "/user/queue/room-membership";
  private static final String ROOM_MEMBERSHIP_URL = "/api/v1/rooms/me";
  private static final String TIMER_URL = "/api/v1/timer";
  private static final String TODOS_URL = "/api/v1/todos";
  private static final String FOCUS_SUMMARY_URL = "/api/v1/guests/me/focus-summary";
  private static final Instant NOW = Instant.parse("2026-12-07T00:00:00Z");
  private static final LocalDate SEOUL_TODAY = LocalDate.ofInstant(NOW, ZoneId.of("Asia/Seoul"));

  private final HttpClient http = HttpClient.newHttpClient();
  private final WebSocketStompClient stomp = new WebSocketStompClient(new StandardWebSocketClient());
  private final List<StompSession> sessions = new ArrayList<>();
  private final List<Long> guestIdsWithFixtures = new ArrayList<>();
  private long nextOfflineGuestId = 10_000L;

  @LocalServerPort
  private int port;

  @Autowired
  private ObjectMapper objectMapper;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Autowired
  private RoomManager roomManager;

  @Autowired
  private SimpUserRegistry userRegistry;

  @Autowired
  private InMemoryTimerStore timerStore;

  @Autowired
  private FocusSettlementService focusSettlementService;

  @Autowired
  private InMemoryVisitStore visitStore;

  @MockitoSpyBean
  private RoomService roomService;

  @MockitoSpyBean
  private RoomFactory roomFactory;

  @AfterEach
  void disconnectSessionsAndRemoveRoomFixtures() {
    sessions.stream().filter(StompSession::isConnected).forEach(StompSession::disconnect);
    stomp.stop();
    http.close();
    guestIdsWithFixtures.forEach(roomManager::removeParticipation);
  }

  @Test
  void allowsOneConcurrentJoinAndKeepsExistingSeatAtCapacity() throws Exception {
    GuestSession existing = signUp("기존참여자");
    GuestSession first = signUp("신규참여자하나");
    GuestSession second = signUp("신규참여자둘");
    List<Room> rooms = seedOccupiedRooms(existing.guestId());
    RoomParticipant original = roomManager.findParticipation(existing.guestId()).orElseThrow();
    RoomConnection firstConnection = connect(first);
    RoomConnection secondConnection = connect(second);

    // 두 요청을 모두 서버에서 받은 후 실제 배정 로직을 실행한다.
    CountDownLatch requestsArrived = new CountDownLatch(2);
    CountDownLatch startAssignment = new CountDownLatch(1);
    doAnswer(invocation -> {
      requestsArrived.countDown();
      assertThat(startAssignment.await(5, SECONDS)).isTrue();
      return invocation.callRealMethod();
    }).when(roomService).joinRoom(longThat(id -> id == first.guestId() || id == second.guestId()));

    try {
      firstConnection.requestJoin();
      secondConnection.requestJoin();
      assertThat(requestsArrived.await(5, SECONDS)).as("동시에 대기 중인 입장 요청").isTrue();
    } finally {
      startAssignment.countDown();
    }

    JsonNode firstResult = firstConnection.nextResult();
    JsonNode secondResult = secondConnection.nextResult();
    assertThat(List.of(firstResult.path("code").asInt(), secondResult.path("code").asInt()))
        .containsExactlyInAnyOrder(200, 409);

    boolean firstJoined = firstResult.path("code").asInt() == 200;
    GuestSession winner = firstJoined ? first : second;
    GuestSession rejected = firstJoined ? second : first;
    JsonNode success = firstJoined ? firstResult : secondResult;
    JsonNode conflict = firstJoined ? secondResult : firstResult;
    assertThat(success.path("data").path("roomId").asLong()).isEqualTo(rooms.getLast().getRoomId());
    assertThat(conflict.path("message").asString())
        .isEqualTo(ErrorCode.ROOM_CAPACITY_REACHED.getMessage());
    assertThat(roomManager.findParticipation(winner.guestId()).orElseThrow().seatIndex())
        .isEqualTo(19);
    assertThat(roomManager.findParticipation(rejected.guestId())).isEmpty();
    assertThat(rooms).hasSize(50).allSatisfy(room ->
        assertThat(roomManager.findParticipantsByRoomId(room.getRoomId())).hasSize(20));

    RoomConnection existingConnection = connect(existing);
    existingConnection.requestJoin();
    JsonNode existingResult = existingConnection.nextResult();
    assertThat(existingResult.path("code").asInt()).isEqualTo(200);
    JsonNode existingSeat = existingResult.path("data").path("participants")
        .path(Long.toString(existing.guestId()));
    assertThat(existingSeat.path("roomId").asLong()).isEqualTo(original.roomId());
    assertThat(existingSeat.path("seatIndex").asInt()).isEqualTo(original.seatIndex());
    assertThat(existingSeat.path("participationId").asString())
        .isEqualTo(original.participationId().toString());
    assertThat(roomManager.findParticipation(existing.guestId())).contains(original);

    // 인원 상한에 여유가 생긴 뒤에도 방 개수 상한을 확인한다.
    roomManager.removeParticipation(existing.guestId());
    assertThatExceptionOfType(ErrorException.class).isThrownBy(roomManager::generateRoom)
        .satisfies(error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.ROOM_CAPACITY_REACHED));
    verify(roomFactory, times(50)).createRoom();
  }

  @Test
  void favorsConnectedGuestsAmongRoomsWithVacanciesAndAssignsOnlyFreeSeats() throws Exception {
    Room fullRoom = seedRoom(Set.of(),
        signUp("만석접속하나"), signUp("만석접속둘"), signUp("만석접속셋"));

    // 19석을 차지한 방에는 같은 게스트의 두 탭이 연결되어 있다.
    GuestSession guestWithTwoTabs = signUp("두탭참여자");
    Room moreOccupiedRoom = seedRoom(Set.of(19), guestWithTwoTabs);
    connect(guestWithTwoTabs);
    awaitConnectedTabs(guestWithTwoTabs, 2);

    // 18석을 차지한 방에는 서로 다른 두 게스트가 연결되어 있다.
    Set<Integer> freeSeats = Set.of(4, 13);
    Room moreConnectedRoom = seedRoom(freeSeats, signUp("우선접속하나"), signUp("우선접속둘"));
    GuestSession firstGuest = signUp("빈자리요청하나");
    GuestSession secondGuest = signUp("빈자리요청둘");

    joinRoom(firstGuest);
    RoomParticipant firstSeat = roomManager.findParticipation(firstGuest.guestId()).orElseThrow();
    assertThat(firstSeat.roomId()).isEqualTo(moreConnectedRoom.getRoomId());
    assertThat(freeSeats).contains(firstSeat.seatIndex());

    joinRoom(secondGuest);
    RoomParticipant secondSeat = roomManager.findParticipation(secondGuest.guestId()).orElseThrow();
    assertThat(secondSeat.roomId()).isEqualTo(moreConnectedRoom.getRoomId());
    assertThat(List.of(firstSeat.seatIndex(), secondSeat.seatIndex()))
        .containsExactlyInAnyOrderElementsOf(freeSeats);
    assertThat(roomManager.findParticipation(firstGuest.guestId())).contains(firstSeat);
    assertThat(roomManager.findParticipantsByRoomId(fullRoom.getRoomId())).hasSize(20);
    assertThat(roomManager.findParticipantsByRoomId(moreOccupiedRoom.getRoomId())).hasSize(19);
    assertThat(roomManager.findParticipantsByRoomId(moreConnectedRoom.getRoomId())).hasSize(20);
    verify(roomFactory, times(3)).createRoom();
  }

  @Test
  void favorsEarlierRoomWhenConnectedGuestCountsTie() throws Exception {
    // HashMap 순회에서 나중 방이 먼저 나올 수 있는 ID로 생성 순서 비교를 확인한다.
    RoomSettings settings = new RoomSettings(20);
    doReturn(Room.create(31L, settings), Room.create(32L, settings)).when(roomFactory).createRoom();
    Room olderRoom = seedRoom(Set.of(3, 14), signUp("이전방접속자"));
    Room newerRoom = seedRoom(Set.of(19), signUp("최근방접속자"));
    GuestSession guest = signUp("동률방요청자");

    joinRoom(guest);

    RoomParticipant assignment = roomManager.findParticipation(guest.guestId()).orElseThrow();
    assertThat(assignment.roomId()).isEqualTo(olderRoom.getRoomId());
    assertThat(assignment.seatIndex()).isIn(3, 14);
    assertThat(roomManager.findParticipantsByRoomId(newerRoom.getRoomId())).hasSize(19);
    verify(roomFactory, times(2)).createRoom();
  }

  @Test
  void queriesMembershipWithoutAllocatingASeat() throws Exception {
    GuestSession guest = signUp("배정조회게스트");

    JsonNode solo = getData(ROOM_MEMBERSHIP_URL, guest);
    assertSoloMembership(solo);
    assertThat(getData(ROOM_MEMBERSHIP_URL, guest)).isEqualTo(solo);
    assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();
    verify(roomFactory, never()).createRoom();

    joinRoom(guest);
    RoomParticipant original = roomManager.findParticipation(guest.guestId()).orElseThrow();
    JsonNode shared = getData(ROOM_MEMBERSHIP_URL, guest);
    JsonNode assignment = shared.path("assignment");
    assertThat(shared.path("mode").asString()).isEqualTo("SHARED");
    assertThat(assignment.path("roomId").asLong()).isEqualTo(original.roomId());
    assertThat(assignment.path("participationId").asString())
        .isEqualTo(original.participationId().toString());
    assertThat(assignment.path("seatIndex").asInt()).isEqualTo(original.seatIndex());
    assertThat(getData(ROOM_MEMBERSHIP_URL, guest)).isEqualTo(shared);
    assertThat(roomManager.findParticipation(guest.guestId())).contains(original);
    verify(roomFactory, times(1)).createRoom();
  }

  @Test
  void releasesSeatAndRemovesEmptyRoomWhilePreservingStudyState() throws Exception {
    GuestSession guest = signUp("개인모드전환");
    GuestSession other = signUp("방에남는게스트");
    joinRoom(guest);
    joinRoom(other);
    long roomId = roomManager.findParticipation(guest.guestId()).orElseThrow().roomId();
    assertThat(roomManager.findParticipantsByRoomId(roomId))
        .containsOnlyKeys(guest.guestId(), other.guestId());
    JsonNode otherMembership = getData(ROOM_MEMBERSHIP_URL, other);

    long currentTodoId = createAndSelectTodo(guest);
    DailyFocusId focusId = new DailyFocusId(guest.guestId(), SEOUL_TODAY);
    try {
      TimerState running = prepareRunningFocus(guest.guestId());
      JsonNode timerBefore = getData(TIMER_URL, guest);
      assertThat(timerBefore.path("status").asString()).isEqualTo("RUNNING");
      assertThat(timerBefore.path("intervalId").asString()).isEqualTo(running.intervalId().toString());
      assertThat(timerBefore.path("endsAt").asString()).isEqualTo(running.endsAt().toString());
      assertThat(timerBefore.path("serverNow").asString()).isEqualTo(NOW.toString());
      JsonNode currentTodoBefore = getData(TODOS_URL, guest).path("currentTodo");
      assertThat(currentTodoBefore.path("todoId").asLong()).isEqualTo(currentTodoId);
      JsonNode focusBefore = getData(FOCUS_SUMMARY_URL, guest);
      assertThat(focusBefore.path("todayFocusMs").asLong()).isEqualTo(165_000L);
      assertThat(focusBefore.path("visitFocusMs").asLong()).isEqualTo(45_000L);

      assertNoContent(send("DELETE", ROOM_MEMBERSHIP_URL, null, guest));

      assertThat(roomManager.findParticipation(guest.guestId())).isEmpty();
      assertThat(roomManager.findParticipantsByRoomId(roomId)).containsOnlyKeys(other.guestId());
      assertThat(roomManager.findRoomByGuestId(other.guestId()).map(Room::getRoomId))
          .contains(roomId);
      assertThat(getData(ROOM_MEMBERSHIP_URL, other)).isEqualTo(otherMembership);
      assertSoloMembership(getData(ROOM_MEMBERSHIP_URL, guest));
      assertThat(getData(TIMER_URL, guest)).isEqualTo(timerBefore);
      assertThat(timerStore.find(guest.guestId())).contains(running);
      assertThat(getData(TODOS_URL, guest).path("currentTodo")).isEqualTo(currentTodoBefore);
      assertThat(getData(FOCUS_SUMMARY_URL, guest)).isEqualTo(focusBefore);
      assertThat(jdbcTemplate.queryForObject("""
          select total_focus_ms from daily_focus where guest_id = ? and focus_date = ?
          """, Long.class, guest.guestId(), SEOUL_TODAY)).isEqualTo(120_000L);
    } finally {
      visitStore.removePendingWritesById(focusId);
    }

    assertNoContent(send("DELETE", ROOM_MEMBERSHIP_URL, null, other));
    assertThat(roomManager.findParticipantsByRoomId(roomId)).isEmpty();
    assertThat(roomManager.findAvailableRoom(ignored -> false)).isEmpty();
    assertNoContent(send("DELETE", ROOM_MEMBERSHIP_URL, null, guest));
  }

  @Test
  void publishesMembershipChangesOncePerTabAndOnlyToTheGuest() throws Exception {
    GuestSession guest = signUp("모드동기화");
    GuestSession other = signUp("모드관찰자");

    // 같은 방의 다른 게스트도 자신의 통지를 받을 수 있는 상태로 준비한다.
    RoomConnection otherTab = connect(other);
    JsonFrames otherMembership = otherTab.subscribeToMembership();
    otherTab.requestJoin();
    assertThat(otherTab.nextResult().path("code").asInt()).isEqualTo(200);
    JsonNode otherShared = nextMembership(otherMembership);
    assertThat(otherShared.path("mode").asString()).isEqualTo("SHARED");

    RoomConnection firstTab = connect(guest);
    JsonFrames firstMembership = firstTab.subscribeToMembership();
    RoomConnection secondTab = connect(guest);
    JsonFrames secondMembership = secondTab.subscribeToMembership();

    firstTab.requestJoin();
    assertThat(firstTab.nextResult().path("code").asInt()).isEqualTo(200);
    JsonNode shared = nextMembership(firstMembership);
    assertThat(shared.path("mode").asString()).isEqualTo("SHARED");
    assertThat(shared.path("assignment").path("roomId"))
        .isEqualTo(otherShared.path("assignment").path("roomId"));
    assertThat(shared).isEqualTo(getData(ROOM_MEMBERSHIP_URL, guest));
    assertThat(nextMembership(secondMembership)).isEqualTo(shared);

    assertNoContent(send("DELETE", ROOM_MEMBERSHIP_URL, null, guest));
    JsonNode solo = nextMembership(firstMembership);
    assertSoloMembership(solo);
    assertThat(nextMembership(secondMembership)).isEqualTo(solo);

    assertThat(firstMembership.messages.poll(300, MILLISECONDS)).as("첫 탭 추가 통지").isNull();
    assertThat(secondMembership.messages.poll(300, MILLISECONDS)).as("두 번째 탭 추가 통지").isNull();
    assertThat(otherMembership.messages.poll(300, MILLISECONDS)).as("다른 게스트 통지").isNull();
  }

  private JsonNode nextMembership(JsonFrames frames) throws InterruptedException {
    JsonNode event = frames.next("방 참여 상태 STOMP 통지");
    assertThat(event.path("type").asString()).isEqualTo("ROOM_MEMBERSHIP_CHANGED");
    return event.path("data");
  }

  private void joinRoom(GuestSession guest) throws Exception {
    RoomConnection connection = connect(guest);
    connection.requestJoin();
    assertThat(connection.nextResult().path("code").asInt()).isEqualTo(200);
  }

  private void assertSoloMembership(JsonNode membership) {
    assertThat(membership.path("mode").asString()).isEqualTo("SOLO");
    assertThat(membership.path("assignment").isNull()).isTrue();
  }

  private long createAndSelectTodo(GuestSession guest) throws Exception {
    HttpResponse<String> created = send("POST", TODOS_URL, """
        {"title":"집중할 일","createRequestId":"%s"}
        """.formatted(UUID.randomUUID()), guest);
    assertThat(created.statusCode()).isEqualTo(201);
    long todoId = objectMapper.readTree(created.body()).path("data").path("todoId").asLong();
    assertNoContent(send("PUT", TODOS_URL + "/current", """
        {"todoId":%d}
        """.formatted(todoId), guest));
    return todoId;
  }

  private TimerState prepareRunningFocus(long guestId) {
    jdbcTemplate.update("""
        insert into daily_focus
          (guest_id, focus_date, total_focus_ms, created_at, last_modified_at)
        values (?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
        """, guestId, SEOUL_TODAY, 120_000L);
    TimerDurations durations = new TimerDurations(25, 5, 15);
    long durationMs = durations.durationMs(TimerState.Phase.FOCUS);
    Instant startedAt = NOW.minusSeconds(45);
    TimerState running = new TimerState(UUID.randomUUID(), TimerState.Phase.FOCUS,
        TimerState.Status.RUNNING, durationMs, startedAt, startedAt.plusMillis(durationMs),
        null, durations, 0);
    timerStore.update(guestId, current -> running);
    return focusSettlementService.settle(guestId, NOW).orElseThrow();
  }

  private JsonNode getData(String path, GuestSession guest) throws Exception {
    HttpResponse<String> response = send("GET", path, null, guest);
    assertThat(response.statusCode()).isEqualTo(200);
    return objectMapper.readTree(response.body()).path("data");
  }

  private void assertNoContent(HttpResponse<String> response) {
    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(response.body()).isEmpty();
  }

  private Room seedRoom(Set<Integer> freeSeats, GuestSession... connectedGuests) throws Exception {
    Room room = roomManager.generateRoom();
    int nextConnectedGuest = 0;
    for (int seatIndex = 0; seatIndex < room.getSettings().maxParticipants(); seatIndex++) {
      if (freeSeats.contains(seatIndex)) {
        continue;
      }
      long guestId;
      if (nextConnectedGuest < connectedGuests.length) {
        guestId = connectedGuests[nextConnectedGuest++].guestId();
      } else {
        guestId = nextOfflineGuestId++;
        guestIdsWithFixtures.add(guestId);
      }
      roomManager.addParticipation(new RoomParticipant(
          UUID.randomUUID(), guestId, room.getRoomId(), seatIndex, NOW));
    }

    for (GuestSession guest : connectedGuests) {
      connect(guest);
      awaitConnectedTabs(guest, 1);
    }
    return room;
  }

  private void awaitConnectedTabs(GuestSession guest, int count) {
    await("방 배정에 사용할 STOMP 연결").atMost(5, SECONDS).until(() -> {
      SimpUser user = userRegistry.getUser(Long.toString(guest.guestId()));
      return user != null && user.getSessions().size() == count;
    });
  }

  private List<Room> seedOccupiedRooms(long existingGuestId) {
    List<Room> rooms = new ArrayList<>();
    for (int index = 0; index < 999; index++) {
      int seatIndex = index % 20;
      if (seatIndex == 0) {
        rooms.add(roomManager.generateRoom());
      }
      long guestId = index == 0 ? existingGuestId : 10_000L + index;
      if (index != 0) {
        guestIdsWithFixtures.add(guestId);
      }
      roomManager.addParticipation(new RoomParticipant(
          UUID.randomUUID(), guestId, rooms.getLast().getRoomId(), seatIndex, NOW));
    }
    return rooms;
  }

  private GuestSession signUp(String nickname) throws Exception {
    HttpResponse<String> response = send("POST", "/api/v1/guests/signup", """
        {"nickname":"%s"}
        """.formatted(nickname), null);
    assertThat(response.statusCode()).isEqualTo(204);
    String cookie = response.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
    Long guestId = jdbcTemplate.queryForObject(
        "select guest_id from guest where nickname = ?", Long.class, nickname);
    guestIdsWithFixtures.add(guestId);
    return new GuestSession(guestId, cookie);
  }

  private HttpResponse<String> send(String method, String path, String body, GuestSession guest)
      throws Exception {
    var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .timeout(Duration.ofSeconds(10))
        .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(body));
    if (body != null) {
      request.header(HttpHeaders.CONTENT_TYPE, "application/json");
    }
    if (guest != null) {
      request.header(HttpHeaders.COOKIE, guest.cookie());
    }
    return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private RoomConnection connect(GuestSession guest) throws Exception {
    WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
    headers.add(HttpHeaders.COOKIE, guest.cookie());
    StompSession session = stomp.connectAsync("ws://localhost:" + port + "/ws-stomp", headers,
            new StompHeaders(), new StompSessionHandlerAdapter() {})
        .get(5, SECONDS);
    sessions.add(session);
    return new RoomConnection(session);
  }

  private record GuestSession(long guestId, String cookie) {
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class FixedClockConfig {

    @Bean
    @Primary
    Clock roomTestClock() {
      return Clock.fixed(NOW, ZoneOffset.UTC);
    }
  }

  private final class RoomConnection {

    private final StompSession session;
    private final JsonFrames assignments = new JsonFrames();

    private RoomConnection(StompSession session) {
      this.session = session;
      session.subscribe(ASSIGNMENT_SUBSCRIPTION, assignments);
    }

    private void requestJoin() {
      session.send(JOIN_DESTINATION, new byte[0]);
    }

    private JsonNode nextResult() throws InterruptedException {
      return assignments.next("방 배정 STOMP 응답");
    }

    private JsonFrames subscribeToMembership() throws InterruptedException {
      JsonFrames membership = new JsonFrames();
      session.subscribe(MEMBERSHIP_SUBSCRIPTION, membership);

      // 같은 세션에서 방 구독을 먼저 보낸 뒤 테스트 응답을 받아 브로커가 구독을 처리했는지 확인한다.
      JsonFrames probe = new JsonFrames();
      StompSession.Subscription timerSubscription = session.subscribe("/user/queue/timer", probe);
      try {
        session.send("/app/timer/test", new byte[0]);
        assertThat(probe.next("방 구독 준비 확인").path("type").asString()).isEqualTo("TIMER_TEST");
      } finally {
        timerSubscription.unsubscribe();
      }
      return membership;
    }
  }

  private final class JsonFrames implements StompFrameHandler {

    private final BlockingQueue<JsonNode> messages = new LinkedBlockingQueue<>();

    private JsonNode next(String description) throws InterruptedException {
      JsonNode message = messages.poll(5, SECONDS);
      assertThat(message).as(description).isNotNull();
      return message;
    }

    @Override
    public Type getPayloadType(StompHeaders headers) {
      return byte[].class;
    }

    @Override
    public void handleFrame(StompHeaders headers, Object payload) {
      messages.add(objectMapper.readTree((byte[]) payload));
    }
  }
}
