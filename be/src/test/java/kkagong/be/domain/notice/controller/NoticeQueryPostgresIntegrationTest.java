package kkagong.be.domain.notice.controller;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.service.AuthService;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.domain.notice.enums.NoticeStatus;
import kkagong.be.domain.sanction.enums.GuestSanctionType;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(properties = {
    "spring.jpa.show-sql=false",
    "kkagong.guest.expiration-cleanup-cron=-",
    "kkagong.guest.access-ip-cleanup-cron=-",
    "kkagong.admin.moderation-audit-cleanup-cron=-",
    "kkagong.network.trusted-proxies="
})
@AutoConfigureMockMvc
@ActiveProfiles("postgresql")
class NoticeQueryPostgresIntegrationTest {

  private static final String POSTGRES_URL = System.getenv("GUEST_DELETION_POSTGRES_URL");
  private static final String POSTGRES_USER = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  private static final String POSTGRES_PASSWORD = System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  private static final String SCHEMA = "notice_query_" + UUID.randomUUID().toString().replace("-", "");
  private static final String PATH = "/api/v1/notices";
  private static final String DETAIL_PATH = PATH + "/{noticeId}";
  private static final String LIKE_PATH = DETAIL_PATH + "/like";
  private static final String READ_PATH = DETAIL_PATH + "/read";
  private static final String BLOCKED_IP = "192.0.2.31";
  private static final String TITLE = "운영 공지";
  private static final String BODY = "서비스 이용에 참고해 주세요.";
  private static final OffsetDateTime PUBLISHED_AT = OffsetDateTime.parse("2026-12-16T08:15:00Z");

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

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", NoticeQueryPostgresIntegrationTest::jdbcUrl);
    registry.add("spring.datasource.username", () -> POSTGRES_USER);
    registry.add("spring.datasource.password", () -> POSTGRES_PASSWORD);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
  }

  @BeforeEach
  void clearNoticesAndIpBlocks() {
    transaction().executeWithoutResult(ignored -> {
      jdbc.update("DELETE FROM notice");
      jdbc.update("DELETE FROM ip_block");
    });
  }

  @AfterAll
  static void dropTestSchema() {
    var cleanup = new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), POSTGRES_USER, POSTGRES_PASSWORD));
    cleanup.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  @DisplayName("V31에서 비로그인 방문자도 게시 공지를 조회하며 likedByMe는 null이다")
  void allowsAnonymousListAndDetailWithNullLikedByMe() throws Exception {
    assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version = '31'", Boolean.class))
        .isTrue();
    long noticeId = insertNotice(TITLE, NoticeStatus.PUBLISHED, PUBLISHED_AT);
    insertLike(noticeId, signUp("공지 독자").guestId());

    mvc.perform(get(PATH)).andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(jsonPath("$.data.notices.length()").value(1)).andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.notices[0].noticeId").value(noticeId))
        .andExpect(jsonPath("$.data.notices[0].title").value(TITLE))
        .andExpect(jsonPath("$.data.notices[0].firstPublishedAt").value(PUBLISHED_AT.toInstant().toString()))
        .andExpect(jsonPath("$.data.notices[0].likeCount").value(1))
        .andExpect(jsonPath("$.data.notices[0].likedByMe").value(nullValue()));

    mvc.perform(get(DETAIL_PATH, noticeId)).andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(jsonPath("$.data.body").value(BODY)).andExpect(jsonPath("$.data.likeCount").value(1))
        .andExpect(jsonPath("$.data.likedByMe").value(nullValue()));
  }

  @Test
  @DisplayName("초안과 게시를 내린 공지는 목록에서 제외되고 상세 조회는 404다")
  void hidesDraftAndUnpublishedNotices() throws Exception {
    long draftId = insertNotice("게시 전 초안", NoticeStatus.DRAFT, null);
    long publishedId = insertNotice(TITLE, NoticeStatus.PUBLISHED, PUBLISHED_AT);
    mvc.perform(get(DETAIL_PATH, publishedId)).andExpect(status().isOk());

    // 첫 게시 시각을 남긴 채 상태만 바꿔도 공개 조회에서 빠진다.
    transaction().executeWithoutResult(ignored -> jdbc.update("UPDATE notice SET status = 'DRAFT' WHERE id = ?", publishedId));

    mvc.perform(get(PATH)).andExpect(status().isOk()).andExpect(jsonPath("$.data.notices.length()").value(0))
        .andExpect(jsonPath("$.data.totalElements").value(0));
    for (long noticeId : List.of(draftId, publishedId)) {
      mvc.perform(get(DETAIL_PATH, noticeId)).andExpect(status().isNotFound());
    }
  }

  @Test
  @DisplayName("목록은 최초 게시 시각과 공지 ID 내림차순으로 페이지 처리한다")
  void pagesByFirstPublicationAndBreaksTiesByNoticeId() throws Exception {
    long firstAtLatestTime = insertNotice("첫 번째 같은 시각 공지", NoticeStatus.PUBLISHED, PUBLISHED_AT);
    long oldest = insertNotice("오래된 공지", NoticeStatus.PUBLISHED, PUBLISHED_AT.minusDays(1));
    long lastAtLatestTime = insertNotice("나중에 등록한 같은 시각 공지", NoticeStatus.PUBLISHED, PUBLISHED_AT);
    insertNotice("목록에 포함되지 않는 초안", NoticeStatus.DRAFT, null);

    mvc.perform(get(PATH).param("size", "2")).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.page").value(0)).andExpect(jsonPath("$.data.size").value(2))
        .andExpect(jsonPath("$.data.totalElements").value(3)).andExpect(jsonPath("$.data.totalPages").value(2))
        .andExpect(jsonPath("$.data.notices.length()").value(2))
        .andExpect(jsonPath("$.data.notices[0].noticeId").value(lastAtLatestTime))
        .andExpect(jsonPath("$.data.notices[1].noticeId").value(firstAtLatestTime));
    mvc.perform(get(PATH).param("size", "2").param("page", "1")).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.page").value(1)).andExpect(jsonPath("$.data.totalElements").value(3))
        .andExpect(jsonPath("$.data.notices.length()").value(1))
        .andExpect(jsonPath("$.data.notices[0].noticeId").value(oldest));
  }

  @Test
  @DisplayName("목록과 상세는 같은 전체 좋아요 수와 인증된 게스트별 본인 상태를 반환한다")
  void countsLikesAndResolvesViewerStateForBothReads() throws Exception {
    long noticeId = insertNotice(TITLE, NoticeStatus.PUBLISHED, PUBLISHED_AT);
    var likedGuest = signUp("좋아요 누른 독자");
    var anotherGuest = signUp("다른 독자");
    insertLike(noticeId, likedGuest.guestId());
    insertLike(noticeId, signUp("두 번째 좋아요 독자").guestId());

    assertLikeState(noticeId, likedGuest, 2, true);
    assertLikeState(noticeId, anotherGuest, 2, false);
  }

  @Test
  @DisplayName("전체 서비스 제한은 공지 조회에 적용되고 공동 카페 제한은 공지 조회를 허용한다")
  void enforcesFullServiceRestrictionOnNoticeReads() throws Exception {
    long noticeId = insertNotice(TITLE, NoticeStatus.PUBLISHED, PUBLISHED_AT);
    var restrictedGuest = signUp("전체 제한 게스트");
    var sharedRoomRestrictedGuest = signUp("공동 카페 제한 게스트");
    insertRestriction(restrictedGuest.guestId(), GuestSanctionType.FULL_SERVICE_RESTRICTION);
    insertRestriction(sharedRoomRestrictedGuest.guestId(), GuestSanctionType.SHARED_ROOM_RESTRICTION);

    for (String path : List.of(PATH, PATH + "/" + noticeId)) {
      mvc.perform(get(path).cookie(restrictedGuest.cookie())).andExpect(status().isForbidden())
          .andExpect(jsonPath("$.data.reasonCode").value("FULL_SERVICE_RESTRICTED"));
      mvc.perform(get(path).cookie(sharedRoomRestrictedGuest.cookie())).andExpect(status().isOk());
    }
  }

  @Test
  @DisplayName("IP 차단은 쿠키 유무와 관계없이 공지 목록과 상세에 적용된다")
  void blocksNoticeReadsFromBlockedIpWithAndWithoutCookie() throws Exception {
    long noticeId = insertNotice(TITLE, NoticeStatus.PUBLISHED, PUBLISHED_AT);
    var guest = signUp("차단 IP 독자");
    blockTestIp();

    for (String path : List.of(PATH, PATH + "/" + noticeId)) {
      mvc.perform(get(path).with(fromAddress(BLOCKED_IP))).andExpect(status().isForbidden())
          .andExpect(jsonPath("$.data.reasonCode").value("IP_BLOCKED"));
      mvc.perform(get(path).cookie(guest.cookie()).with(fromAddress(BLOCKED_IP))).andExpect(status().isForbidden())
          .andExpect(jsonPath("$.data.reasonCode").value("IP_BLOCKED"));
      mvc.perform(get(path).cookie(guest.cookie()).with(fromAddress("192.0.2.32"))).andExpect(status().isOk());
    }
  }

  @Test
  @DisplayName("같은 쿠키로 좋아요 등록·취소를 반복해도 전체 수는 한 번씩만 바뀐다")
  void repeatsLikeAndUnlikeWithoutAffectingAnotherGuest() throws Exception {
    long noticeId = insertNotice(TITLE, NoticeStatus.PUBLISHED, PUBLISHED_AT);
    var guest = signUp("좋아요 독자");
    var other = signUp("다른 독자");
    insertLike(noticeId, other.guestId());

    assertLikeChange(HttpMethod.PUT, noticeId, guest, 2, true);
    assertLikeChange(HttpMethod.PUT, noticeId, guest, 2, true);
    assertThat(likeOwners(noticeId)).containsExactlyInAnyOrder(guest.guestId(), other.guestId());
    assertLikeState(noticeId, guest, 2, true);

    assertLikeChange(HttpMethod.DELETE, noticeId, guest, 1, false);
    assertLikeChange(HttpMethod.DELETE, noticeId, guest, 1, false);
    assertThat(likeOwners(noticeId)).containsExactly(other.guestId());
    assertLikeState(noticeId, guest, 1, false);
    assertLikeState(noticeId, other, 1, true);
  }

  @Test
  @DisplayName("같은 게스트의 두 탭에서 동시에 등록·취소해도 전체 수는 한 번씩만 바뀐다")
  void appliesConcurrentLikesAndUnlikesOnlyOnce() throws Exception {
    long noticeId = insertNotice(TITLE, NoticeStatus.PUBLISHED, PUBLISHED_AT);
    var guest = signUp("두 탭 독자");
    var other = signUp("다른 독자");
    insertLike(noticeId, other.guestId());

    assertConcurrentLikeChanges(HttpMethod.PUT, noticeId, guest, 2, true);
    assertThat(likeOwners(noticeId)).containsExactlyInAnyOrder(guest.guestId(), other.guestId());
    assertLikeState(noticeId, guest, 2, true);

    assertConcurrentLikeChanges(HttpMethod.DELETE, noticeId, guest, 1, false);
    assertThat(likeOwners(noticeId)).containsExactly(other.guestId());
    assertLikeState(noticeId, guest, 1, false);
    assertLikeState(noticeId, other, 1, true);
  }

  @Test
  @DisplayName("좋아요 등록·취소는 유효한 게스트 쿠키와 게시 상태를 요구한다")
  void requiresValidCookieAndPublishedNoticeForLikes() throws Exception {
    long noticeId = insertNotice(TITLE, NoticeStatus.PUBLISHED, PUBLISHED_AT);
    long draftId = insertNotice("게시 전 초안", NoticeStatus.DRAFT, null);
    long unpublishedId = insertNotice("게시를 내린 공지", NoticeStatus.DRAFT, PUBLISHED_AT);
    var guest = signUp("공지 독자");
    insertLike(unpublishedId, guest.guestId());

    for (HttpMethod method : List.of(HttpMethod.PUT, HttpMethod.DELETE)) {
      mvc.perform(request(method, LIKE_PATH, noticeId)).andExpect(status().isUnauthorized());
      mvc.perform(request(method, LIKE_PATH, noticeId).cookie(new Cookie("guestId", "invalid")))
          .andExpect(status().isUnauthorized());
      for (long hiddenNoticeId : List.of(draftId, unpublishedId, Long.MAX_VALUE)) {
        mvc.perform(request(method, LIKE_PATH, hiddenNoticeId).cookie(guest.cookie())).andExpect(status().isNotFound());
      }
    }

    assertThat(likeOwners(noticeId)).isEmpty();
    assertThat(likeOwners(draftId)).isEmpty();
    assertThat(likeOwners(unpublishedId)).containsExactly(guest.guestId());
  }

  @Test
  @DisplayName("전체 서비스 제한과 IP 차단은 좋아요 변경을 거부하고 공동 카페 제한은 허용한다")
  void enforcesServiceRestrictionAndIpBlockOnLikes() throws Exception {
    long noticeId = insertNotice(TITLE, NoticeStatus.PUBLISHED, PUBLISHED_AT);
    var restricted = signUp("전체 제한 게스트");
    var sharedRoomRestricted = signUp("공동 카페 제한 게스트");
    var blocked = signUp("차단 IP 독자");
    insertLike(noticeId, restricted.guestId());
    insertRestriction(restricted.guestId(), GuestSanctionType.FULL_SERVICE_RESTRICTION);
    insertRestriction(sharedRoomRestricted.guestId(), GuestSanctionType.SHARED_ROOM_RESTRICTION);
    blockTestIp();

    for (HttpMethod method : List.of(HttpMethod.PUT, HttpMethod.DELETE)) {
      mvc.perform(request(method, LIKE_PATH, noticeId).cookie(restricted.cookie()))
          .andExpect(status().isForbidden()).andExpect(jsonPath("$.data.reasonCode").value("FULL_SERVICE_RESTRICTED"));
      mvc.perform(request(method, LIKE_PATH, noticeId).cookie(blocked.cookie()).with(fromAddress(BLOCKED_IP)))
          .andExpect(status().isForbidden()).andExpect(jsonPath("$.data.reasonCode").value("IP_BLOCKED"));
      assertThat(likeOwners(noticeId)).containsExactly(restricted.guestId());
    }

    assertLikeChange(HttpMethod.PUT, noticeId, sharedRoomRestricted, 2, true);
    assertLikeChange(HttpMethod.DELETE, noticeId, sharedRoomRestricted, 1, false);
    assertThat(likeOwners(noticeId)).containsExactly(restricted.guestId());
  }

  @Test
  void countsConcurrentReadsOnceAndIncludesAnonymousBrowsers() throws Exception {
    long noticeId = insertNotice(TITLE, NoticeStatus.PUBLISHED, PUBLISHED_AT);
    var reader = signUp("공지 읽은 게스트");
    var other = signUp("공지 안 읽은 게스트");

    mvc.perform(get(DETAIL_PATH, noticeId).cookie(reader.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.viewCount").value(0))
        .andExpect(jsonPath("$.data.readByMe").value(false));
    mvc.perform(request(HttpMethod.HEAD, DETAIL_PATH, noticeId)).andExpect(status().isOk())
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));

    assertConcurrentReads(noticeId, reader.cookie(), 1);
    var browser = mvc.perform(get(DETAIL_PATH, noticeId)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.viewCount").value(1))
        .andExpect(jsonPath("$.data.readByMe").value(nullValue()))
        .andReturn().getResponse().getCookie("noticeViewer");
    assertThat(browser).isNotNull();
    assertThat(browser.isHttpOnly()).isTrue();
    assertConcurrentReads(noticeId, browser, 2);

    mvc.perform(request(HttpMethod.PUT, READ_PATH, noticeId).cookie(reader.cookie(), browser))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.viewCount").value(2))
        .andExpect(jsonPath("$.data.readByMe").value(true));
    mvc.perform(request(HttpMethod.PUT, READ_PATH, noticeId).cookie(browser))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.viewCount").value(2))
        .andExpect(jsonPath("$.data.readByMe").value(nullValue()));
    mvc.perform(get(PATH).cookie(reader.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.notices[0].viewCount").value(2))
        .andExpect(jsonPath("$.data.notices[0].readByMe").value(true));
    mvc.perform(get(DETAIL_PATH, noticeId).cookie(other.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.viewCount").value(2))
        .andExpect(jsonPath("$.data.readByMe").value(false));
    mvc.perform(get(PATH)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.notices[0].readByMe").value(nullValue()));
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notice_read WHERE notice_id = ?", Long.class, noticeId))
        .isEqualTo(2L);
  }

  @Test
  void rejectsReadsWithoutAnIdentityOrPublishedNoticeAndAppliesRestrictions() throws Exception {
    long noticeId = insertNotice(TITLE, NoticeStatus.PUBLISHED, PUBLISHED_AT);
    long draftId = insertNotice("미게시 공지", NoticeStatus.DRAFT, null);
    var restricted = signUp("읽음 제한 게스트");
    insertRestriction(restricted.guestId(), GuestSanctionType.FULL_SERVICE_RESTRICTION);
    blockTestIp();

    mvc.perform(request(HttpMethod.PUT, READ_PATH, noticeId)).andExpect(status().isBadRequest());
    var browser = new Cookie("noticeViewer", UUID.randomUUID().toString());
    mvc.perform(request(HttpMethod.PUT, READ_PATH, draftId).cookie(browser)).andExpect(status().isNotFound());
    mvc.perform(request(HttpMethod.PUT, READ_PATH, noticeId).cookie(browser).with(fromAddress(BLOCKED_IP)))
        .andExpect(status().isForbidden());
    mvc.perform(request(HttpMethod.PUT, READ_PATH, noticeId).cookie(restricted.cookie()))
        .andExpect(status().isForbidden());
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notice_read", Long.class)).isZero();
  }

  private void assertConcurrentReads(long noticeId, Cookie cookie, int expectedCount) throws Exception {
    var startTogether = new CyclicBarrier(2);
    Callable<Void> tabRequest = () -> {
      startTogether.await(5, SECONDS);
      mvc.perform(request(HttpMethod.PUT, READ_PATH, noticeId).cookie(cookie))
          .andExpect(status().isOk()).andExpect(jsonPath("$.data.viewCount").value(expectedCount));
      return null;
    };
    try (var executor = Executors.newFixedThreadPool(2)) {
      for (var result : executor.invokeAll(List.of(tabRequest, tabRequest), 10, SECONDS)) {
        result.get();
      }
    }
  }

  private void assertConcurrentLikeChanges(HttpMethod method, long noticeId, GuestSession guest,
      int count, boolean liked) throws Exception {
    var startTogether = new CyclicBarrier(2);
    Callable<Void> tabRequest = () -> {
      // 같은 쿠키를 가진 두 탭이 출발점에 모인 뒤 요청을 보낸다.
      startTogether.await(5, SECONDS);
      assertLikeChange(method, noticeId, guest, count, liked);
      return null;
    };
    try (var executor = Executors.newFixedThreadPool(2)) {
      for (var result : executor.invokeAll(List.of(tabRequest, tabRequest), 10, SECONDS)) {
        result.get();
      }
    }
  }

  private void assertLikeChange(HttpMethod method, long noticeId, GuestSession guest, int count, boolean liked)
      throws Exception {
    mvc.perform(request(method, LIKE_PATH, noticeId).cookie(guest.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.noticeId").value(noticeId))
        .andExpect(jsonPath("$.data.likeCount").value(count))
        .andExpect(jsonPath("$.data.likedByMe").value(liked));
  }

  private void assertLikeState(long noticeId, GuestSession guest, int count, boolean liked) throws Exception {
    mvc.perform(get(PATH).cookie(guest.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.notices[0].likeCount").value(count))
        .andExpect(jsonPath("$.data.notices[0].likedByMe").value(liked));
    mvc.perform(get(DETAIL_PATH, noticeId).cookie(guest.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.likeCount").value(count)).andExpect(jsonPath("$.data.likedByMe").value(liked));
  }

  private List<Long> likeOwners(long noticeId) {
    return jdbc.queryForList("SELECT guest_id FROM notice_like WHERE notice_id = ?", Long.class, noticeId);
  }

  private void blockTestIp() {
    transaction().executeWithoutResult(ignored -> jdbc.update("""
        INSERT INTO ip_block (ip_address, started_at, expires_at)
        VALUES (CAST(? AS inet), CURRENT_TIMESTAMP - INTERVAL '1 minute', CURRENT_TIMESTAMP + INTERVAL '1 hour')
        """, BLOCKED_IP));
  }

  private long insertNotice(String title, NoticeStatus status, OffsetDateTime firstPublishedAt) {
    return transaction().execute(ignored -> jdbc.queryForObject("""
        INSERT INTO notice (title, body, status, first_published_at) VALUES (?, ?, ?, ?) RETURNING id
        """, Long.class, title, BODY, status.name(), firstPublishedAt));
  }

  private void insertLike(long noticeId, long guestId) {
    transaction().executeWithoutResult(ignored ->
        jdbc.update("INSERT INTO notice_like (notice_id, guest_id) VALUES (?, ?)", noticeId, guestId));
  }

  private void insertRestriction(long guestId, GuestSanctionType type) {
    var appliedAt = OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(1);
    transaction().executeWithoutResult(ignored ->
        jdbc.update("INSERT INTO guest_sanction (guest_id, type, applied_at) VALUES (?, ?, ?)", guestId, type.name(), appliedAt));
  }

  private GuestSession signUp(String nickname) {
    String token = guestService.guestSignUp(new GuestSignUpRequest(nickname, null, null));
    return new GuestSession(authService.validateHttpSession(token), new Cookie("guestId", token));
  }

  private static RequestPostProcessor fromAddress(String address) {
    return request -> {
      request.setRemoteAddr(address);
      return request;
    };
  }

  private TransactionTemplate transaction() {
    return new TransactionTemplate(transactionManager);
  }

  private static String jdbcUrl() {
    return POSTGRES_URL + (POSTGRES_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  private record GuestSession(long guestId, Cookie cookie) {
  }
}
