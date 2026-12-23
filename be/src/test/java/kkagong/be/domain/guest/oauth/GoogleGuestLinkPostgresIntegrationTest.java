package kkagong.be.domain.guest.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import kkagong.be.domain.guest.service.GuestExpirationScheduler;
import kkagong.be.domain.guest.service.SessionTokenGenerator;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;

@EnabledIfEnvironmentVariable(named = "GUEST_DELETION_POSTGRES_URL", matches = "jdbc:postgresql:.+")
@SpringBootTest(properties = {
    "kkagong.oauth.google.enabled=true", "kkagong.oauth.kakao.enabled=true",
    "spring.jpa.show-sql=false", "kkagong.guest.expiration-cleanup-cron=-"
})
@AutoConfigureMockMvc
@ActiveProfiles("postgresql")
class GoogleGuestLinkPostgresIntegrationTest {

  private static final String SCHEMA = "google_link_" + UUID.randomUUID().toString().replace("-", "");
  private static final String CLIENT_ID = "test-google-link-client";
  private static final String KAKAO_CLIENT_ID = "test-kakao-rest-api-key";
  private static final String KAKAO_SECRET = "test-kakao-client-secret";
  private static final String GOOGLE_LINK = "/api/v1/guests/me/oauth/google/link";
  private static final String GOOGLE_LINK_CALLBACK = GOOGLE_LINK + "/callback";
  private static final String GOOGLE_LOGIN = "/api/v1/guests/oauth/google/login";
  private static final String GOOGLE_LOGIN_CALLBACK = GOOGLE_LOGIN + "/callback";
  private static final String GOOGLE_SIGNUP = "/api/v1/guests/oauth/google/signup";
  private static final String KAKAO_LINK = "/api/v1/guests/me/oauth/kakao/link";
  private static final String KAKAO_LOGIN = "/api/v1/guests/oauth/kakao/login";
  private static final String KAKAO_SIGNUP = "/api/v1/guests/oauth/kakao/signup";
  private static final String KAKAO_LOGIN_COOKIE = "__Host-KAKAO_LOGIN_FLOW";
  private static final String KAKAO_SIGNUP_COOKIE = "__Host-KAKAO_SIGNUP";
  private static final String REDIRECT_URI = "https://api.example.test" + GOOGLE_LINK_CALLBACK;
  private static final String LOGIN_FLOW_COOKIE = "__Host-GOOGLE_LOGIN_FLOW";
  private static final String SIGNUP_COOKIE = "__Host-GOOGLE_SIGNUP";

  @TestBean(methodName = "testGoogleClientRegistration")
  private ClientRegistration googleGuestClientRegistration;

  @TestBean(methodName = "testKakaoClientRegistration")
  private ClientRegistration kakaoGuestClientRegistration;

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate transactions;
  @Autowired private GuestExpirationScheduler expirationScheduler;
  @Autowired private SessionTokenGenerator tokens;
  @Autowired private ObjectMapper json;

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", GoogleGuestLinkPostgresIntegrationTest::jdbcUrl);
    registry.add("spring.datasource.username", GoogleGuestLinkPostgresIntegrationTest::username);
    registry.add("spring.datasource.password", GoogleGuestLinkPostgresIntegrationTest::password);
    registry.add("spring.flyway.schemas", () -> SCHEMA);
  }

  static ClientRegistration testGoogleClientRegistration() {
    String issuer = Provider.SERVER.issuer();
    return CommonOAuth2Provider.GOOGLE.getBuilder("google")
        .clientId(CLIENT_ID).clientSecret("test-client-secret")
        .issuerUri(issuer).authorizationUri(issuer + "/authorize")
        .tokenUri(issuer + "/token").jwkSetUri(issuer + "/jwks")
        .redirectUri(REDIRECT_URI).scope(OidcScopes.OPENID)
        .clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(true).build())
        .build();
  }

  static ClientRegistration testKakaoClientRegistration() {
    var kakao = new KakaoOidcConfiguration().kakaoGuestClientRegistration(
        KAKAO_CLIENT_ID, KAKAO_SECRET, "https://api.example.test" + KAKAO_LINK + "/callback");
    // 실제 카카오 클라이언트 설정에서 엔드포인트만 테스트용 OIDC 서버로 바꾼다.
    String issuer = Provider.KAKAO.issuer();
    return ClientRegistration.withClientRegistration(kakao)
        .issuerUri(issuer).authorizationUri(issuer + "/authorize")
        .tokenUri(issuer + "/token").jwkSetUri(issuer + "/jwks").build();
  }

  @AfterAll
  static void cleanUp() {
    Provider.SERVER.server.stop(0);
    Provider.KAKAO.server.stop(0);
    new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), username(), password()))
        .execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
  }

  @Test
  void upgradesLegacyTimerSettingsAndKeepsMinuteWritesCompatible() {
    String schema = SCHEMA + "_v40";
    var dataSource = new DriverManagerDataSource(jdbcUrl().replace(SCHEMA, schema), username(), password());
    var legacyJdbc = new JdbcTemplate(dataSource);
    try {
      Flyway.configure().dataSource(dataSource).schemas(schema).target("40").load().migrate();
      long guestId = legacyJdbc.queryForObject("""
          INSERT INTO guest (nickname, character_type, drink_type, last_seen_at, expires_at)
          VALUES ('V40 timer', 'Default_Male', 'Americano_ICE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP + INTERVAL '30 days')
          RETURNING guest_id
          """, Long.class);
      legacyJdbc.update("""
          INSERT INTO guest_setting (guest_id, focus_minutes, short_break_minutes, long_break_minutes, auto_transition)
          VALUES (?, 42, 7, 18, FALSE)
          """, guestId);
      Flyway.configure().dataSource(dataSource).schemas(schema).load().migrate();

      assertThat(legacyJdbc.queryForMap("""
          SELECT focus_seconds, short_break_seconds, long_break_seconds, auto_transition
          FROM guest_setting WHERE guest_id = ?
          """, guestId)).containsAllEntriesOf(Map.of(
          "focus_seconds", 2520, "short_break_seconds", 420, "long_break_seconds", 1080, "auto_transition", false));

      legacyJdbc.update("UPDATE guest_setting SET focus_seconds = 1530 WHERE guest_id = ?", guestId);
      legacyJdbc.update("UPDATE guest_setting SET focus_minutes = 25, short_break_minutes = 8 WHERE guest_id = ?", guestId);
      assertThat(legacyJdbc.queryForMap("""
          SELECT focus_seconds, focus_minutes, short_break_seconds FROM guest_setting WHERE guest_id = ?
          """, guestId)).containsAllEntriesOf(Map.of(
          "focus_seconds", 1530, "focus_minutes", 25, "short_break_seconds", 480));
    } finally {
      legacyJdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
    }
  }

  @Test
  void storesAndReadsTimerSettingsWithSecondPrecision() throws Exception {
    var guest = signUp("초 단위 타이머");
    mvc.perform(patch("/api/v1/guests/me/timer-settings").cookie(guest.cookie())
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"focusSeconds":1530,"shortBreakSeconds":330,"longBreakSeconds":930}
                """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.focusSeconds").value(1530))
        .andExpect(jsonPath("$.data.shortBreakSeconds").value(330))
        .andExpect(jsonPath("$.data.longBreakSeconds").value(930));

    assertThat(jdbc.queryForMap("""
        SELECT focus_seconds, short_break_seconds, long_break_seconds
        FROM guest_setting WHERE guest_id = ?
        """, guest.id())).containsAllEntriesOf(Map.of(
        "focus_seconds", 1530, "short_break_seconds", 330, "long_break_seconds", 930));
    mvc.perform(post("/api/v1/guests/me").cookie(guest.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.guestSettings.focusSeconds").value(1530))
        .andExpect(jsonPath("$.data.guestSettings.shortBreakSeconds").value(330))
        .andExpect(jsonPath("$.data.guestSettings.longBreakSeconds").value(930));
    mvc.perform(get("/api/v1/timer").cookie(guest.cookie()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.durationMs").value(1_530_000));
  }

  @Test
  void linksToTheExistingGuestAndKeepsTheOriginalSession() throws Exception {
    var guest = signUp("구글 연동");
    var start = start(guest.cookie());
    String code = issueCode(start, "original-subject");
    callback(guest.cookie(), start.state(), code).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("LINKED"))
        .andExpect(result -> assertThat(result.getResponse().getCookie("guestId")).isNull());

    var identity = identityFor(guest.id());
    assertThat(identity).containsEntry("provider", "GOOGLE")
        .containsEntry("issuer", Provider.SERVER.issuer()).containsEntry("subject", "original-subject");
    mvc.perform(post("/api/v1/guests/me").cookie(guest.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.guestProfile.nickname").value("구글 연동"));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM guest_session WHERE guest_id = ?", Long.class, guest.id()))
        .isEqualTo(1L);

    // 별도로 시작한 동일 계정 연동은 DB 연결과 최초 연결 시각을 그대로 유지한다.
    var retry = start(guest.cookie());
    callback(guest.cookie(), retry.state(), issueCode(retry, "original-subject")).andExpect(status().isOk());
    assertThat(identityFor(guest.id())).isEqualTo(identity);
  }

  @Test
  void rejectsAnotherGuestAndAnotherDeviceBeforeExchangingTheCode() throws Exception {
    var guest = signUp("연동 시작자");
    var stranger = signUp("다른 게스트");
    String otherToken = tokens.generate();
    transactions.executeWithoutResult(ignored -> jdbc.update("""
        INSERT INTO guest_session (guest_id, token_hash, expires_at)
        VALUES (?, ?, CURRENT_TIMESTAMP + INTERVAL '1 day')
        """, guest.id(), tokens.hashForLookup(otherToken)));
    var start = start(guest.cookie());
    String code = issueCode(start, "same-session-only");
    int before = Provider.SERVER.exchanges.get();

    callback(new Cookie("guestId", otherToken), start.state(), code).andExpect(status().isForbidden());
    callback(stranger.cookie(), start.state(), code).andExpect(status().isForbidden());
    assertThat(Provider.SERVER.exchanges.get()).isEqualTo(before);
    callback(guest.cookie(), start.state(), code).andExpect(status().isOk());
    callback(guest.cookie(), start.state(), code).andExpect(status().isBadRequest());
    assertThat(Provider.SERVER.exchanges.get()).isEqualTo(before + 1);
  }

  @Test
  void logsInToTheGuestAlreadyLinkedToTheGoogleAccount() throws Exception {
    var owner = signUp("구글 최초 연결");
    var other = signUp("구글 중복 연결");
    var first = start(owner.cookie());
    callback(owner.cookie(), first.state(), issueCode(first, "shared-subject")).andExpect(status().isOk());
    var second = start(other.cookie());
    var switched = callback(other.cookie(), second.state(), issueCode(second, "shared-subject"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("LOGGED_IN")).andReturn().getResponse().getCookie("guestId");
    assertThat(switched).isNotNull();
    assertThat(switched.getValue()).isNotIn(owner.cookie().getValue(), other.cookie().getValue());
    mvc.perform(post("/api/v1/guests/me").cookie(switched)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.userId").value(Long.toString(owner.id())));
    mvc.perform(post("/api/v1/guests/me").cookie(other.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.userId").value(Long.toString(other.id())));
    var third = start(owner.cookie());
    callback(owner.cookie(), third.state(), issueCode(third, "different-subject")).andExpect(status().isConflict());
    assertThat(identityFor(owner.id())).containsEntry("subject", "shared-subject");
    assertNoIdentity(other.id());
  }

  @Test
  void rejectsUnauthenticatedExpiredAndRevokedSessionsAndInvalidState() throws Exception {
    var guest = signUp("만료 연동 확인");
    mvc.perform(post(GOOGLE_LINK).contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnauthorized());
    mvc.perform(post(GOOGLE_LINK).cookie(guest.cookie())
        .contentType(MediaType.APPLICATION_FORM_URLENCODED)).andExpect(status().isUnsupportedMediaType());
    var start = start(guest.cookie());
    String code = issueCode(start, "expired-session");
    mvc.perform(get(GOOGLE_LINK_CALLBACK).param("state", start.state()).param("code", code))
        .andExpect(status().isUnauthorized());
    callback(guest.cookie(), "invalid-state", code).andExpect(status().isBadRequest());
    transactions.executeWithoutResult(ignored -> jdbc.update("""
        UPDATE guest_session SET created_at = CURRENT_TIMESTAMP - INTERVAL '1 day', expires_at = CURRENT_TIMESTAMP
        WHERE guest_id = ?
        """, guest.id()));
    callback(guest.cookie(), start.state(), code).andExpect(status().isUnauthorized());
    assertNoIdentity(guest.id());

    var revoked = signUp("폐기 연동 확인");
    var revokedStart = start(revoked.cookie());
    revoke(revoked.id());
    callback(revoked.cookie(), revokedStart.state(), issueCode(revokedStart, "revoked-session"))
        .andExpect(status().isUnauthorized());
    assertNoIdentity(revoked.id());
  }

  @Test
  void rejectsInvalidNonceAndRechecksRevocationAfterTokenExchange() throws Exception {
    var guest = signUp("콜백 재검증");
    var invalid = start(guest.cookie());
    String invalidCode = Provider.SERVER.issue("wrong-nonce", "invalid-nonce", () -> {});
    callback(guest.cookie(), invalid.state(), invalidCode).andExpect(status().isBadRequest());
    assertNoIdentity(guest.id());

    var valid = start(guest.cookie());
    String code = Provider.SERVER.issue(valid.nonce(), "late-revocation", () -> revoke(guest.id()));
    callback(guest.cookie(), valid.state(), code).andExpect(status().isUnauthorized());
    assertNoIdentity(guest.id());
  }

  @Test
  void signsInToExistingGuestWithNewSessionAndPreservesOtherDevice() throws Exception {
    var guest = signUp("소셜 로그인 주인");
    var link = start(guest.cookie());
    callback(guest.cookie(), link.state(), issueCode(link, "returning-social-user")).andExpect(status().isOk());
    String oldHash = tokens.hashForLookup(guest.cookie().getValue());
    var oldSession = jdbc.queryForMap("SELECT * FROM guest_session WHERE token_hash = ?", oldHash);
    long guestsBefore = rowCount("guest");

    // 이전 쿠키가 유효하지 않아도 구글 로그인은 처음부터 진행할 수 있다.
    var staleCookie = new Cookie("guestId", "0".repeat(64));
    var started = startLogin(staleCookie);
    var response = mvc.perform(loginCallback(started, issueCode(started.authorization(), "returning-social-user"))
        .cookie(started.browserCookie(), staleCookie))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("LOGGED_IN"))
        .andExpect(jsonPath("$.data.guestId").value(guest.id())).andReturn().getResponse();

    Cookie issued = response.getCookie("guestId");
    assertThat(issued).isNotNull();
    assertThat(issued.getValue()).isNotEqualTo(guest.cookie().getValue());
    assertThat(issued.isHttpOnly()).isTrue();
    assertThat(issued.getSecure()).isTrue();
    assertThat(issued.getAttribute("SameSite")).isEqualTo("Lax");
    assertThat(response.getCookie(LOGIN_FLOW_COOKIE).getMaxAge()).isZero();
    String newHash = tokens.hashForLookup(issued.getValue());
    assertThat(jdbc.queryForMap("SELECT * FROM guest_session WHERE token_hash = ?", oldHash)).isEqualTo(oldSession);
    assertThat(jdbc.queryForObject("SELECT guest_id FROM guest_session WHERE token_hash = ?", Long.class, newHash))
        .isEqualTo(guest.id());
    Instant expiry = jdbc.queryForObject("SELECT expires_at FROM guest_session WHERE token_hash = ?",
        OffsetDateTime.class, newHash).toInstant();
    assertThat((long) issued.getMaxAge()).isBetween(Duration.between(Instant.now(), expiry).getSeconds(), 30L * 86_400L);
    assertThat(rowCount("guest")).isEqualTo(guestsBefore);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM guest_session WHERE guest_id = ?", Long.class, guest.id()))
        .isEqualTo(2L);

    // 서로 다른 두 쿠키가 원래 프로필에 동일하게 접근할 수 있는지도 확인한다.
    for (Cookie cookie : new Cookie[] {guest.cookie(), issued}) {
      mvc.perform(post("/api/v1/guests/me").cookie(cookie)).andExpect(status().isOk())
          .andExpect(jsonPath("$.data.guestProfile.nickname").value("소셜 로그인 주인"));
    }
  }

  @Test
  void returnsSignupRequiredForUnlinkedAccountWithoutCreatingGuestOrSession() throws Exception {
    long guestsBefore = rowCount("guest");
    long identitiesBefore = rowCount("guest_identity");
    long sessionsBefore = rowCount("guest_session");
    var started = startLogin();

    var response = mvc.perform(loginCallback(started, issueCode(started.authorization(), "unlinked-social-user"))
        .cookie(started.browserCookie()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("SIGNUP_REQUIRED"))
        .andExpect(jsonPath("$.data.guestId").doesNotExist()).andReturn().getResponse();

    assertThat(response.getCookie("guestId")).isNull();
    assertThat(response.getCookie(SIGNUP_COOKIE)).isNotNull();
    assertThat(rowCount("guest")).isEqualTo(guestsBefore);
    assertThat(rowCount("guest_identity")).isEqualTo(identitiesBefore);
    assertThat(rowCount("guest_session")).isEqualTo(sessionsBefore);
  }

  @Test
  void acceptsLoginCallbackOnlyForTheStartingBrowserAndConsumesStateOnce() throws Exception {
    var started = startLogin();
    var differentBrowser = startLogin();
    String code = issueCode(started.authorization(), "login-browser-only");
    int before = Provider.SERVER.exchanges.get();

    mvc.perform(loginCallback(started, code)).andExpect(status().isBadRequest());
    mvc.perform(loginCallback(started, code).cookie(differentBrowser.browserCookie())).andExpect(status().isForbidden());
    mvc.perform(head(GOOGLE_LOGIN_CALLBACK)
        .param("state", started.authorization().state()).param("code", code).cookie(started.browserCookie()))
        .andExpect(status().isUnauthorized());
    assertThat(Provider.SERVER.exchanges.get()).isEqualTo(before);
    mvc.perform(loginCallback(started, code).cookie(started.browserCookie())).andExpect(status().isOk());
    mvc.perform(loginCallback(started, code).cookie(started.browserCookie())).andExpect(status().isBadRequest());
    assertThat(Provider.SERVER.exchanges.get()).isEqualTo(before + 1);
  }

  @Test
  void rollsBackVisitAndReturnsNoGuestCookieWhenNewSessionCannotBeSaved() throws Exception {
    var guest = signUp("소셜 세션 롤백");
    var link = start(guest.cookie());
    callback(guest.cookie(), link.state(), issueCode(link, "rollback-social-user")).andExpect(status().isOk());
    var previous = jdbc.queryForMap("SELECT last_seen_at, expires_at FROM guest WHERE guest_id = ?", guest.id());
    long sessionsBefore = rowCount("guest_session");
    var started = startLogin();

    transactions.executeWithoutResult(ignored -> jdbc.execute("""
        ALTER TABLE guest_session ADD CONSTRAINT reject_social_login_test_session
        CHECK (guest_id <> %d) NOT VALID
        """.formatted(guest.id())));
    try {
      var response = mvc.perform(loginCallback(started, issueCode(started.authorization(), "rollback-social-user"))
          .cookie(started.browserCookie())).andExpect(status().isInternalServerError()).andReturn().getResponse();
      assertThat(response.getCookie("guestId")).isNull();
      assertThat(jdbc.queryForMap("SELECT last_seen_at, expires_at FROM guest WHERE guest_id = ?", guest.id()))
          .isEqualTo(previous);
      assertThat(rowCount("guest_session")).isEqualTo(sessionsBefore);
    } finally {
      transactions.executeWithoutResult(ignored -> jdbc.execute("""
          ALTER TABLE guest_session DROP CONSTRAINT reject_social_login_test_session
          """));
    }
  }

  @Test
  void signsUpVerifiedAccountWithDefaultSettingsAndFirstSession() throws Exception {
    Cookie ticket = signupTicket("new-social-guest");
    assertThat(ticket.isHttpOnly()).isTrue();
    assertThat(ticket.getSecure()).isTrue();
    assertThat(ticket.getAttribute("SameSite")).isEqualTo("Lax");
    assertThat(ticket.getMaxAge()).isEqualTo(300);
    var response = mvc.perform(signupRequest().cookie(ticket)).andExpect(status().isCreated())
        .andExpect(jsonPath("$.data.status").value("SIGNED_UP")).andReturn().getResponse();

    Cookie session = response.getCookie("guestId");
    assertThat(session).isNotNull();
    assertThat(session.isHttpOnly()).isTrue();
    assertThat(session.getMaxAge()).isPositive();
    assertThat(response.getCookie(SIGNUP_COOKIE).getMaxAge()).isZero();
    long guestId = json.readTree(response.getContentAsString()).path("data").path("guestId").asLong();
    assertThat(identityFor(guestId)).containsEntry("issuer", Provider.SERVER.issuer())
        .containsEntry("provider", "GOOGLE").containsEntry("subject", "new-social-guest");
    String hash = tokens.hashForLookup(session.getValue());
    assertThat(jdbc.queryForMap("SELECT guest_id, token_hash FROM guest_session WHERE guest_id = ?", guestId))
        .containsEntry("guest_id", guestId).containsEntry("token_hash", hash);
    assertThat(jdbc.queryForMap("SELECT nickname, auth_token_hash FROM guest WHERE guest_id = ?", guestId))
        .containsEntry("nickname", "까공이").containsEntry("auth_token_hash", null);

    mvc.perform(post("/api/v1/guests/me").cookie(session)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.guestProfile.nickname").value("까공이"))
        .andExpect(jsonPath("$.data.guestSettings.focusSeconds").value(1500))
        .andExpect(jsonPath("$.data.guestSettings.autoTransition").value(true));
    // 이미 소비된 증표는 새 쿠키 없이 다시 보내도 가입을 만들 수 없다.
    mvc.perform(signupRequest().cookie(ticket)).andExpect(status().isBadRequest());
    var login = startLogin();
    mvc.perform(loginCallback(login, issueCode(login.authorization(), "new-social-guest")).cookie(login.browserCookie()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.guestId").value(guestId));
  }

  @Test
  void pointsExistingGuestToLinkAtCallbackAndRechecksCookieBeforeSignup() throws Exception {
    var guest = signUp("기존 공부 기록");
    var started = startLogin(guest.cookie());
    var response = mvc.perform(loginCallback(started, issueCode(started.authorization(), "must-link"))
        .cookie(started.browserCookie(), guest.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("LINK_REQUIRED")).andReturn().getResponse();
    assertThat(response.getCookie(SIGNUP_COOKIE)).isNull();
    assertThat(response.getCookie("guestId")).isNull();
    assertNoIdentity(guest.id());

    Cookie ticket = signupTicket("recheck-at-signup");
    long guestsBefore = rowCount("guest");
    var linkResponse = mvc.perform(signupRequest().cookie(ticket, guest.cookie()))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.data.status").value("LINK_REQUIRED"))
        .andReturn().getResponse();
    assertThat(linkResponse.getCookie("guestId")).isNull();
    assertThat(rowCount("guest")).isEqualTo(guestsBefore);

    transactions.executeWithoutResult(ignored -> jdbc.update("""
        UPDATE guest_session SET created_at = CURRENT_TIMESTAMP - INTERVAL '1 day', expires_at = CURRENT_TIMESTAMP
        WHERE guest_id = ?
        """, guest.id()));
    mvc.perform(signupRequest().cookie(ticket, guest.cookie())).andExpect(status().isCreated());
    assertThat(rowCount("guest")).isEqualTo(guestsBefore + 1);
  }

  @Test
  void rejectsSignupWithoutAValidTicket() throws Exception {
    long guestsBefore = rowCount("guest");
    mvc.perform(signupRequest()).andExpect(status().isBadRequest());
    mvc.perform(signupRequest().cookie(new Cookie(SIGNUP_COOKIE, "0".repeat(64))))
        .andExpect(status().isBadRequest());
    assertThat(rowCount("guest")).isEqualTo(guestsBefore);
  }

  @Test
  void allowsOnlyOneConcurrentSignupForTheSameGoogleAccount() throws Exception {
    Cookie first = signupTicket("concurrent-signup");
    Cookie second = signupTicket("concurrent-signup");
    long guestsBefore = rowCount("guest");
    long settingsBefore = rowCount("guest_setting");
    long sessionsBefore = rowCount("guest_session");
    var ready = new CountDownLatch(2);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var a = executor.submit(() -> submitSignupTogether(first, ready));
      var b = executor.submit(() -> submitSignupTogether(second, ready));
      var responses = List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
      assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsExactlyInAnyOrder(201, 409);
      assertThat(responses).filteredOn(item -> item.getStatus() == 409)
          .allSatisfy(item -> assertThat(item.getCookie("guestId")).isNull());
    }
    assertThat(rowCount("guest")).isEqualTo(guestsBefore + 1);
    assertThat(rowCount("guest_setting")).isEqualTo(settingsBefore + 1);
    assertThat(rowCount("guest_session")).isEqualTo(sessionsBefore + 1);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM guest_identity WHERE subject = 'concurrent-signup'", Long.class))
        .isEqualTo(1L);
  }

  @Test
  void rollsBackTheWholeSignupOnIdentitySaveFailureAndCanRetry() throws Exception {
    Cookie ticket = signupTicket("rollback-signup");
    long guestsBefore = rowCount("guest");
    long settingsBefore = rowCount("guest_setting");
    long identitiesBefore = rowCount("guest_identity");
    long sessionsBefore = rowCount("guest_session");
    transactions.executeWithoutResult(ignored -> jdbc.execute("""
        ALTER TABLE guest_identity ADD CONSTRAINT reject_google_signup_test
        CHECK (subject <> 'rollback-signup') NOT VALID
        """));
    try {
      var failure = mvc.perform(signupRequest().cookie(ticket)).andExpect(status().isInternalServerError())
          .andReturn().getResponse();
      assertThat(failure.getCookie("guestId")).isNull();
      assertThat(rowCount("guest")).isEqualTo(guestsBefore);
      assertThat(rowCount("guest_setting")).isEqualTo(settingsBefore);
      assertThat(rowCount("guest_identity")).isEqualTo(identitiesBefore);
      assertThat(rowCount("guest_session")).isEqualTo(sessionsBefore);
    } finally {
      transactions.executeWithoutResult(ignored -> jdbc.execute("""
          ALTER TABLE guest_identity DROP CONSTRAINT reject_google_signup_test
          """));
    }
    mvc.perform(signupRequest().cookie(ticket)).andExpect(status().isCreated());
  }

  @Test
  void linksKakaoToTheSameGuestAsGoogleAndLogsInFromAnotherGuest() throws Exception {
    var owner = signUp("카카오 연동 주인");
    var other = signUp("카카오 중복 연동");
    var google = start(owner.cookie());
    callback(owner.cookie(), google.state(), issueCode(google, "same-subject")).andExpect(status().isOk());
    mvc.perform(post("/api/v1/guests/me").cookie(owner.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.socialLinked").value(true))
        .andExpect(jsonPath("$.data.linkedProviders.length()").value(1))
        .andExpect(jsonPath("$.data.linkedProviders[0]").value("GOOGLE"));
    mvc.perform(post(KAKAO_LINK).contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnauthorized());
    Link kakao = startKakaoLink(owner.cookie());
    String code = Provider.KAKAO.issue(kakao.nonce(), "same-subject", () -> {});
    mvc.perform(kakaoLinkCallback(kakao, code).cookie(other.cookie())).andExpect(status().isForbidden());
    mvc.perform(kakaoLinkCallback(kakao, code).cookie(owner.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("LINKED"));

    Link duplicate = startKakaoLink(other.cookie());
    var switched = mvc.perform(kakaoLinkCallback(duplicate,
            Provider.KAKAO.issue(duplicate.nonce(), "same-subject", () -> {})).cookie(other.cookie()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("LOGGED_IN"))
        .andReturn().getResponse().getCookie("guestId");
    assertThat(switched).isNotNull();
    mvc.perform(post("/api/v1/guests/me").cookie(switched)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.userId").value(Long.toString(owner.id())));
    assertNoIdentity(other.id());
    mvc.perform(post("/api/v1/guests/me").cookie(other.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.socialLinked").value(false))
        .andExpect(jsonPath("$.data.linkedProviders").isArray())
        .andExpect(jsonPath("$.data.linkedProviders.length()").value(0));
    assertThat(jdbc.queryForList("""
        SELECT provider, issuer, subject FROM guest_identity WHERE guest_id = ? ORDER BY provider
        """, owner.id())).containsExactly(
        Map.of("provider", "GOOGLE", "issuer", Provider.SERVER.issuer(), "subject", "same-subject"),
        Map.of("provider", "KAKAO", "issuer", Provider.KAKAO.issuer(), "subject", "same-subject"));

    var before = jdbc.queryForList("SELECT * FROM guest_session WHERE guest_id = ?", owner.id());
    var login = startKakaoLogin();
    var loggedIn = mvc.perform(kakaoLoginCallback(login, "same-subject").cookie(login.browserCookie()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("LOGGED_IN"))
        .andExpect(jsonPath("$.data.guestId").value(owner.id())).andReturn().getResponse();
    Cookie issued = loggedIn.getCookie("guestId");
    assertThat(issued).isNotNull();
    assertThat(issued.getValue()).isNotEqualTo(owner.cookie().getValue());
    assertThat(jdbc.queryForList("SELECT * FROM guest_session WHERE guest_id = ?", owner.id()))
        .hasSize(before.size() + 1).containsAll(before);
    mvc.perform(post("/api/v1/guests/me").cookie(issued)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.guestProfile.nickname").value("카카오 연동 주인"))
        .andExpect(jsonPath("$.data.socialLinked").value(true))
        .andExpect(jsonPath("$.data.linkedProviders.length()").value(2))
        .andExpect(jsonPath("$.data.linkedProviders[0]").value("GOOGLE"))
        .andExpect(jsonPath("$.data.linkedProviders[1]").value("KAKAO"));
  }

  @Test
  void signsUpKakaoWithProviderBoundTicketAndDefaultSettings() throws Exception {
    var started = startKakaoLogin();
    var response = mvc.perform(kakaoLoginCallback(started, "kakao-signup").cookie(started.browserCookie()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("SIGNUP_REQUIRED"))
        .andReturn().getResponse();
    var ticket = response.getCookie(KAKAO_SIGNUP_COOKIE);
    assertThat(ticket).isNotNull();
    assertThat(ticket.getSecure()).isTrue();
    assertThat(response.getCookie("guestId")).isNull();
    mvc.perform(signupRequest().cookie(new Cookie(SIGNUP_COOKIE, ticket.getValue())))
        .andExpect(status().isBadRequest());

    var signedUp = mvc.perform(post(KAKAO_SIGNUP).contentType(MediaType.APPLICATION_JSON).content("{}").cookie(ticket))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.data.status").value("SIGNED_UP"))
        .andReturn().getResponse();
    long guestId = json.readTree(signedUp.getContentAsString()).path("data").path("guestId").asLong();
    assertThat(identityFor(guestId)).containsEntry("provider", "KAKAO")
        .containsEntry("issuer", Provider.KAKAO.issuer()).containsEntry("subject", "kakao-signup");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM guest_session WHERE guest_id = ?", Long.class, guestId))
        .isEqualTo(1L);
    mvc.perform(post("/api/v1/guests/me").cookie(signedUp.getCookie("guestId"))).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.guestSettings.focusSeconds").value(1500))
        .andExpect(jsonPath("$.data.guestSettings.autoTransition").value(true));
    mvc.perform(post(KAKAO_SIGNUP).contentType(MediaType.APPLICATION_JSON).content("{}").cookie(ticket))
        .andExpect(status().isBadRequest());
  }

  @Test
  void rejectsKakaoCallbackForAnotherProviderAndRejectsUnexpectedIssuer() throws Exception {
    var kakao = startKakaoLogin();
    var google = startLogin();
    int before = Provider.KAKAO.exchanges.get();
    String wrongIssuerCode = Provider.KAKAO.issue(kakao.authorization().nonce(), "wrong-issuer",
        Provider.SERVER.issuer(), () -> {});

    mvc.perform(get(KAKAO_LOGIN + "/callback").param("state", google.authorization().state()).param("code", wrongIssuerCode)
        .cookie(kakao.browserCookie())).andExpect(status().isBadRequest());
    assertThat(Provider.KAKAO.exchanges.get()).isEqualTo(before);
    var response = mvc.perform(get(KAKAO_LOGIN + "/callback").param("state", kakao.authorization().state())
        .param("code", wrongIssuerCode).cookie(kakao.browserCookie())).andExpect(status().isBadRequest())
        .andReturn().getResponse();
    assertThat(Provider.KAKAO.exchanges.get()).isEqualTo(before + 1);
    assertThat(response.getCookie(KAKAO_SIGNUP_COOKIE)).isNull();
    assertThat(response.getCookie("guestId")).isNull();
  }

  @Test
  void offersLinkInsteadOfKakaoSignupWhenGuestCookieIsActive() throws Exception {
    var guest = signUp("카카오 연동 안내");
    var started = startKakaoLogin();
    var response = mvc.perform(kakaoLoginCallback(started, "kakao-link-required")
        .cookie(started.browserCookie(), guest.cookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("LINK_REQUIRED")).andReturn().getResponse();
    assertThat(response.getCookie(KAKAO_SIGNUP_COOKIE)).isNull();
    assertThat(response.getCookie("guestId")).isNull();
    assertNoIdentity(guest.id());
  }

  @ParameterizedTest
  @EnumSource(GuestOAuthProvider.class)
  void preservesLinkedRecordsAndRecoversThemAfterExpiredSession(GuestOAuthProvider provider) throws Exception {
    var linked = signUp(provider == GuestOAuthProvider.GOOGLE ? "구글 휴면 기록" : "카카오 휴면 기록");
    var anonymous = signUp("일반 휴면 기록");
    String subject = "retained-" + provider.path();
    if (provider == GuestOAuthProvider.GOOGLE) {
      var authorization = start(linked.cookie());
      callback(linked.cookie(), authorization.state(), issueCode(authorization, subject)).andExpect(status().isOk());
    } else {
      var authorization = startKakaoLink(linked.cookie());
      mvc.perform(kakaoLinkCallback(authorization, Provider.KAKAO.issue(authorization.nonce(), subject, () -> {}))
          .cookie(linked.cookie())).andExpect(status().isOk());
    }

    LocalDate recordedDate = LocalDate.now(ZoneId.of("Asia/Seoul")).minusDays(45);
    transactions.executeWithoutResult(ignored -> {
      // 계정과 기존 기기 세션 모두 마지막 접속 후 30일이 지난 상태로 만든다.
      jdbc.update("""
          UPDATE guest SET created_at = CURRENT_TIMESTAMP - INTERVAL '45 days',
            last_seen_at = CURRENT_TIMESTAMP - INTERVAL '45 days', expires_at = CURRENT_TIMESTAMP - INTERVAL '15 days'
          WHERE guest_id IN (?, ?)
          """, linked.id(), anonymous.id());
      jdbc.update("""
          UPDATE guest_session SET created_at = CURRENT_TIMESTAMP - INTERVAL '45 days',
            expires_at = CURRENT_TIMESTAMP - INTERVAL '15 days' WHERE guest_id IN (?, ?)
          """, linked.id(), anonymous.id());
      jdbc.update("UPDATE guest_setting SET focus_minutes = 50 WHERE guest_id = ?", linked.id());
      jdbc.update("INSERT INTO daily_focus (guest_id, focus_date, total_focus_ms) VALUES (?, ?, 900000)",
          linked.id(), recordedDate);
      jdbc.update("""
          INSERT INTO todo (guest_id, create_request_id, title, planned_date, sort_order)
          VALUES (?, ?, '전에 기록한 할 일', ?, 1)
          """, linked.id(), UUID.randomUUID(), recordedDate);
    });
    String oldHash = tokens.hashForLookup(linked.cookie().getValue());
    var expiredSession = jdbc.queryForMap("SELECT * FROM guest_session WHERE token_hash = ?", oldHash);
    expirationScheduler.deleteExpiredGuests();
    assertThat(jdbc.queryForList("SELECT guest_id FROM guest WHERE guest_id IN (?, ?)",
        Long.class, linked.id(), anonymous.id())).containsExactly(linked.id());
    assertThat(identityFor(linked.id())).containsEntry("provider", provider.name());
    mvc.perform(post("/api/v1/guests/me").cookie(linked.cookie())).andExpect(status().isUnauthorized());

    // 만료된 쿠키를 재사용하지 않고 같은 소셜 계정으로 새 세션을 발급한다.
    var started = provider == GuestOAuthProvider.GOOGLE ? startLogin(linked.cookie()) : startKakaoLogin();
    var callback = provider == GuestOAuthProvider.GOOGLE
        ? loginCallback(started, issueCode(started.authorization(), subject))
        : kakaoLoginCallback(started, subject);
    Cookie recovered = mvc.perform(callback.cookie(started.browserCookie(), linked.cookie()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("LOGGED_IN"))
        .andExpect(jsonPath("$.data.guestId").value(linked.id())).andReturn().getResponse().getCookie("guestId");
    assertThat(recovered).isNotNull();
    assertThat(recovered.getValue()).isNotEqualTo(linked.cookie().getValue());
    assertThat(recovered.getMaxAge()).isGreaterThan((int) Duration.ofDays(29).getSeconds());
    assertThat(jdbc.queryForMap("SELECT * FROM guest_session WHERE token_hash = ?", oldHash)).isEqualTo(expiredSession);
    mvc.perform(post("/api/v1/guests/me").cookie(linked.cookie())).andExpect(status().isUnauthorized());

    // 새 쿠키로 원래 설정과 30일보다 오래된 할 일·집중 기록을 API에서 읽는다.
    mvc.perform(post("/api/v1/guests/me").cookie(recovered)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.userId").value(Long.toString(linked.id())))
        .andExpect(jsonPath("$.data.guestSettings.focusSeconds").value(3000));
    mvc.perform(get("/api/v1/todos").param("date", recordedDate.toString()).cookie(recovered))
        .andExpect(status().isOk()).andExpect(jsonPath("$.data.todos[0].title").value("전에 기록한 할 일"));
    mvc.perform(get("/api/v1/guests/me/focus-history").param("from", recordedDate.toString())
        .param("to", recordedDate.toString()).cookie(recovered)).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.periodTotalMs").value(900000));
  }

  private Link startKakaoLink(Cookie guest) throws Exception {
    var response = mvc.perform(post(KAKAO_LINK).cookie(guest).contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isOk()).andReturn().getResponse();
    return readAuthorization(response.getContentAsString(), "https://api.example.test" + KAKAO_LINK + "/callback");
  }

  private StartedLogin startKakaoLogin() throws Exception {
    var response = mvc.perform(post(KAKAO_LOGIN).contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isOk()).andReturn().getResponse();
    var authorization = readAuthorization(response.getContentAsString(), "https://api.example.test" + KAKAO_LOGIN + "/callback");
    Cookie cookie = response.getCookie(KAKAO_LOGIN_COOKIE);
    assertThat(cookie).isNotNull();
    return new StartedLogin(authorization, cookie);
  }

  private MockHttpServletRequestBuilder kakaoLinkCallback(Link link, String code) {
    return get(KAKAO_LINK + "/callback").param("state", link.state()).param("code", code);
  }

  private MockHttpServletRequestBuilder kakaoLoginCallback(StartedLogin login, String subject) {
    var authorization = login.authorization();
    String code = Provider.KAKAO.issue(authorization.nonce(), subject, () -> {});
    return get(KAKAO_LOGIN + "/callback").param("state", authorization.state()).param("code", code);
  }

  private Cookie signupTicket(String subject) throws Exception {
    var started = startLogin();
    var response = mvc.perform(loginCallback(started, issueCode(started.authorization(), subject))
        .cookie(started.browserCookie())).andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("SIGNUP_REQUIRED")).andReturn().getResponse();
    Cookie signupCookie = response.getCookie(SIGNUP_COOKIE);
    assertThat(signupCookie).isNotNull();
    return signupCookie;
  }

  private MockHttpServletRequestBuilder signupRequest() {
    return post(GOOGLE_SIGNUP).contentType(MediaType.APPLICATION_JSON).content("{}");
  }

  private MockHttpServletResponse submitSignupTogether(Cookie ticket, CountDownLatch ready) throws Exception {
    ready.countDown();
    assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
    return mvc.perform(signupRequest().cookie(ticket)).andReturn().getResponse();
  }

  private Guest signUp(String nickname) throws Exception {
    var cookie = mvc.perform(post("/api/v1/guests/signup").contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(Map.of("nickname", nickname))))
        .andExpect(status().isNoContent()).andReturn().getResponse().getCookie("guestId");
    long id = jdbc.queryForObject("SELECT guest_id FROM guest_session WHERE token_hash = ?", Long.class,
        tokens.hashForLookup(cookie.getValue()));
    return new Guest(id, cookie);
  }

  private Link start(Cookie cookie) throws Exception {
    var response = mvc.perform(post(GOOGLE_LINK).cookie(cookie)
        .contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isOk()).andReturn().getResponse();
    return readAuthorization(response.getContentAsString(), REDIRECT_URI);
  }

  private StartedLogin startLogin(Cookie... cookies) throws Exception {
    var request = post(GOOGLE_LOGIN).contentType(MediaType.APPLICATION_JSON).content("{}");
    if (cookies.length > 0) {
      request.cookie(cookies);
    }
    var response = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse();
    var authorization = readAuthorization(response.getContentAsString(),
        "https://api.example.test" + GOOGLE_LOGIN_CALLBACK);
    Cookie cookie = response.getCookie(LOGIN_FLOW_COOKIE);
    assertThat(cookie).isNotNull();
    assertThat(cookie.isHttpOnly()).isTrue();
    assertThat(cookie.getSecure()).isTrue();
    return new StartedLogin(authorization, cookie);
  }

  private Link readAuthorization(String body, String redirectUri) {
    String url = json.readTree(body).path("data").path("authorizationUrl").asString();
    var params = UriComponentsBuilder.fromUriString(url).build().getQueryParams();
    assertThat(decode(params.getFirst("redirect_uri"))).isEqualTo(redirectUri);
    assertThat(params.getFirst("code_challenge_method")).isEqualTo("S256");
    assertThat(params.getFirst("code_challenge")).isNotBlank();
    return new Link(decode(params.getFirst("state")), decode(params.getFirst("nonce")));
  }

  private MockHttpServletRequestBuilder loginCallback(StartedLogin started, String code) {
    return get(GOOGLE_LOGIN_CALLBACK).param("state", started.authorization().state()).param("code", code);
  }

  private long rowCount(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
  }

  private ResultActions callback(Cookie cookie, String state, String code) throws Exception {
    return mvc.perform(get(GOOGLE_LINK_CALLBACK).cookie(cookie)
        .param("state", state).param("code", code));
  }

  private Map<String, Object> identityFor(long guestId) {
    return jdbc.queryForMap("SELECT * FROM guest_identity WHERE guest_id = ?", guestId);
  }

  private void assertNoIdentity(long guestId) {
    assertThat(jdbc.queryForList("SELECT id FROM guest_identity WHERE guest_id = ?", Long.class, guestId)).isEmpty();
  }

  private void revoke(long guestId) {
    transactions.executeWithoutResult(ignored ->
        jdbc.update("UPDATE guest_session SET revoked_at = CURRENT_TIMESTAMP WHERE guest_id = ?", guestId));
  }

  private String issueCode(Link start, String subject) {
    return Provider.SERVER.issue(start.nonce(), subject, () -> {});
  }

  private static String decode(String value) {
    return URLDecoder.decode(value, StandardCharsets.UTF_8);
  }

  private static String jdbcUrl() {
    String url = System.getenv("GUEST_DELETION_POSTGRES_URL");
    return url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
  }

  private static String username() {
    return System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_USER", "postgres");
  }

  private static String password() {
    return System.getenv().getOrDefault("GUEST_DELETION_POSTGRES_PASSWORD", "");
  }

  private record Guest(long id, Cookie cookie) {}

  private record Link(String state, String nonce) {}

  private record StartedLogin(Link authorization, Cookie browserCookie) {}

  private static final class Provider {
    static final Provider SERVER = new Provider(CLIENT_ID, null);
    static final Provider KAKAO = new Provider(KAKAO_CLIENT_ID, KAKAO_SECRET);
    private final String clientId;
    private final String requiredFormSecret;
    private final Map<String, Reply> codes = new ConcurrentHashMap<>();
    private final AtomicInteger exchanges = new AtomicInteger();
    private final HttpServer server;
    private final RSAKey key;

    private Provider(String clientId, String requiredFormSecret) {
      this.clientId = clientId;
      this.requiredFormSecret = requiredFormSecret;
      try {
        key = new RSAKeyGenerator(2048).keyID(clientId + "-key").generate();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/jwks", exchange -> respond(exchange, 200, new JWKSet(key.toPublicJWK()).toString()));
        server.createContext("/token", this::token);
        server.start();
      } catch (Exception exception) {
        throw new IllegalStateException(exception);
      }
    }

    String issuer() {
      return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    String issue(String nonce, String subject, Runnable onExchange) {
      return issue(nonce, subject, issuer(), onExchange);
    }

    String issue(String nonce, String subject, String tokenIssuer, Runnable onExchange) {
      String code = UUID.randomUUID().toString();
      codes.put(code, new Reply(nonce, subject, tokenIssuer, onExchange));
      return code;
    }

    private void token(HttpExchange exchange) throws IOException {
      try (exchange) {
        String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        if (requiredFormSecret != null && (!form.contains("client_id=" + clientId)
            || !form.contains("client_secret=" + requiredFormSecret)
            || exchange.getRequestHeaders().containsKey("Authorization"))) {
          respond(exchange, 400, "{\"error\":\"invalid_client\"}");
          return;
        }
        String code = java.util.Arrays.stream(form.split("&")).filter(field -> field.startsWith("code="))
            .map(field -> decode(field.substring(5))).findFirst().orElse("");
        Reply reply = codes.remove(code);
        if (reply == null || !form.contains("code_verifier=")) {
          respond(exchange, 400, "{\"error\":\"invalid_grant\"}");
          return;
        }
        exchanges.incrementAndGet();
        reply.onExchange().run();
        Instant now = Instant.now();
        var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
            new JWTClaimsSet.Builder().issuer(reply.issuer()).audience(clientId).subject(reply.subject())
                .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(300)))
                .claim("nonce", reply.nonce()).build());
        token.sign(new RSASSASigner(key));
        respond(exchange, 200, """
            {"access_token":"test-access-token","token_type":"Bearer","expires_in":300,"id_token":"%s"}
            """.formatted(token.serialize()));
      } catch (com.nimbusds.jose.JOSEException exception) {
        throw new IOException(exception);
      }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
      try (exchange) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
      }
    }

    private record Reply(String nonce, String subject, String issuer, Runnable onExchange) {}
  }
}
