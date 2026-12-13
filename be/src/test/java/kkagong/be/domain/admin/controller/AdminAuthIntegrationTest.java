package kkagong.be.domain.admin.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.entity.OperatorRoleAudit;
import kkagong.be.domain.admin.enums.GuestRole;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.domain.admin.repository.OperatorRoleAuditRepository;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.repository.GuestRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "server.address=127.0.0.1",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.show-sql=false",
    "spring.flyway.enabled=false",
    "kkagong.admin.bootstrap.login-id=",
    "kkagong.admin.bootstrap.password="
})
@AutoConfigureTestDatabase(replace = Replace.ANY)
@ActiveProfiles("test")
@TestInstance(Lifecycle.PER_CLASS)
class AdminAuthIntegrationTest {

  private static final String AUTH_PATH = "/api/v1/admin/auth";
  private static final String LOGIN_ID = "test-admin";
  private static final String PASSWORD = "operator-test-password";
  private static final String COOKIE_NAME = "ADMIN_SESSION";
  private static final String CSRF_HEADER = "X-CSRF-TOKEN";

  private final HttpClient http = HttpClient.newHttpClient();
  private long operatorId;

  @LocalServerPort
  private int port;

  @Autowired
  private OperatorAccountRepository operatorAccounts;

  @Autowired
  private OperatorRoleAuditRepository roleAudits;

  @Autowired
  private GuestRepository guestRepository;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Autowired
  private PasswordEncoder passwordEncoder;

  @Autowired
  private ObjectMapper objectMapper;

  @BeforeAll
  void createOperator() {
    operatorId = operatorAccounts.saveAndFlush(
        OperatorAccount.createInitialAdmin(LOGIN_ID, passwordEncoder.encode(PASSWORD))).getOperatorId();
  }

  @AfterAll
  void closeHttpClient() {
    http.close();
  }

  @Test
  @DisplayName("로그인하면 204와 새 운영 세션 쿠키를 반환한다")
  void successfulLoginRotatesAdminSessionCookie() throws Exception {
    var session = newCsrfSession();

    var response = login(session.cookie(), session.token(), PASSWORD);

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(response.body()).isEmpty();
    String setCookie = adminSetCookie(response);
    assertThat(setCookie).contains("Path=/api/v1/admin", "Secure", "HttpOnly", "SameSite=Lax");
    String authenticatedCookie = cookieValue(setCookie);
    assertThat(authenticatedCookie).isNotEqualTo(session.cookie());

    // 허용되지 않은 운영 경로에서 새 쿠키는 인증된 세션, 이전 쿠키는 비인증 요청으로 판정된다.
    assertError(send(request("/api/v1/admin/unmapped").header("Cookie", authenticatedCookie)), 403);
    assertError(send(request("/api/v1/admin/unmapped").header("Cookie", session.cookie())), 401);
  }

  @Test
  @DisplayName("유효한 CSRF 토큰을 보내도 비밀번호가 틀리면 401을 반환한다")
  void invalidPasswordReturnsUnauthorized() throws Exception {
    var session = newCsrfSession();

    var response = login(session.cookie(), session.token(), "incorrect-password");

    assertError(response, 401);
    assertThat(response.headers().allValues("Set-Cookie"))
        .noneMatch(header -> header.startsWith(COOKIE_NAME + "="));
  }

  @Test
  @DisplayName("세션 쿠키와 함께 CSRF 헤더를 보내지 않으면 403을 반환한다")
  void missingCsrfTokenReturnsForbidden() throws Exception {
    var session = newCsrfSession();

    assertError(login(session.cookie(), null, PASSWORD), 403);
  }

  @Test
  @DisplayName("다른 세션에서 받은 CSRF 토큰을 보내면 403을 반환한다")
  void csrfTokenFromAnotherSessionReturnsForbidden() throws Exception {
    var first = newCsrfSession();
    var second = newCsrfSession();
    assertThat(first.cookie()).isNotEqualTo(second.cookie());

    assertError(login(first.cookie(), second.token(), PASSWORD), 403);
  }

  @Test
  @DisplayName("로그인한 세션에서 로그인 전 토큰을 다시 쓰면 403을 반환한다")
  void preLoginCsrfTokenCannotBeReused() throws Exception {
    var session = newCsrfSession();
    var response = login(session.cookie(), session.token(), PASSWORD);
    assertThat(response.statusCode()).isEqualTo(204);
    String authenticatedCookie = cookieValue(adminSetCookie(response));

    // 로그인한 세션에서 새 토큰을 발급한 뒤에도 이전 토큰의 재사용은 거부한다.
    String freshToken = csrfTokenFor(authenticatedCookie);
    assertError(login(authenticatedCookie, session.token(), PASSWORD), 403);
    assertThat(login(authenticatedCookie, freshToken, PASSWORD).statusCode()).isEqualTo(204);
  }

  @Test
  @DisplayName("로그인한 운영자의 ID와 역할을 반환한다")
  void authenticatedOperatorCanReadOwnIdAndRole() throws Exception {
    String cookie = loginAsOperator();

    assertOperator(getMe(cookie), operatorId, OperatorRole.ADMIN);
  }

  @Test
  @DisplayName("운영 세션 쿠키 없이 본인 정보를 요청하면 401을 반환한다")
  void meWithoutAdminSessionReturnsUnauthorized() throws Exception {
    assertError(send(request(AUTH_PATH + "/me")), 401);
  }

  @Test
  @DisplayName("로그아웃 요청에 CSRF 헤더가 없으면 403을 반환하고 세션을 보존한다")
  void logoutWithoutCsrfTokenReturnsForbidden() throws Exception {
    String cookie = loginAsOperator();
    // 세션에 토큰을 발급해 두고 로그아웃 요청의 헤더만 생략한다.
    csrfTokenFor(cookie);

    assertError(logout(cookie, null), 403);
    assertThat(getMe(cookie).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("다른 세션의 토큰으로 로그아웃을 요청하면 403을 반환하고 세션을 보존한다")
  void logoutWithWrongCsrfTokenReturnsForbidden() throws Exception {
    String cookie = loginAsOperator();
    csrfTokenFor(cookie);
    var otherSession = newCsrfSession();

    assertError(logout(cookie, otherSession.token()), 403);
    assertThat(getMe(cookie).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("로그아웃은 빈 204와 만료 쿠키를 반환하고 이전 세션을 폐기한다")
  void logoutExpiresCookieAndInvalidatesAdminSession() throws Exception {
    String cookie = loginAsOperator();
    String token = csrfTokenFor(cookie);

    var response = logout(cookie, token);

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(response.body()).isEmpty();
    assertThat(adminSetCookie(response))
        .contains("Max-Age=0", "Path=/api/v1/admin", "Secure", "HttpOnly", "SameSite=Lax");

    // 만료 응답을 적용하지 않고 로그인 때 받은 쿠키를 다시 보내 서버의 세션 폐기를 확인한다.
    assertError(getMe(cookie), 401);
  }

  @Test
  @DisplayName("관리자는 매니저 권한 변경 사유를 남기고 회수 시 대상의 기존 세션을 폐기한다")
  void adminCanGrantAndRevokeManagerRoleWithAudit() throws Exception {
    long guestId = createGuest();
    var admin = loginWithCsrf(LOGIN_ID);

    assertRoleChange(changeRole(admin, guestId, GuestRole.MANAGER, "업무 배정"), guestId,
        GuestRole.MANAGER);
    var manager = operatorAccounts.findByGuestId(guestId).orElseThrow();
    assertThat(manager.getRole()).isEqualTo(OperatorRole.MANAGER);
    assertThat(manager.isEnabled()).isTrue();
    String managerLoginId = provisionManagerCredentials(guestId);
    String firstCookie = loginAsOperator(managerLoginId);
    String secondCookie = loginAsOperator(managerLoginId);
    assertThat(secondCookie).isNotEqualTo(firstCookie);
    assertOperator(getMe(firstCookie), manager.getOperatorId(), OperatorRole.MANAGER);
    assertOperator(getMe(secondCookie), manager.getOperatorId(), OperatorRole.MANAGER);

    assertRoleChange(changeRole(admin, guestId, GuestRole.USER, "업무 종료"), guestId,
        GuestRole.USER);

    assertThat(operatorAccounts.findByGuestId(guestId).orElseThrow().isEnabled()).isFalse();
    assertThat(auditsFor(guestId))
        .extracting(OperatorRoleAudit::getActorOperatorId, OperatorRoleAudit::getActorRole,
            OperatorRoleAudit::getPreviousRole, OperatorRoleAudit::getNewRole,
            OperatorRoleAudit::getReason)
        .containsExactly(
            tuple(operatorId, OperatorRole.ADMIN, GuestRole.USER, GuestRole.MANAGER, "업무 배정"),
            tuple(operatorId, OperatorRole.ADMIN, GuestRole.MANAGER, GuestRole.USER, "업무 종료"));
    assertError(getMe(firstCookie), 401);
    assertError(getMe(secondCookie), 401);
    assertOperator(getMe(admin.cookie()), operatorId, OperatorRole.ADMIN);
  }

  @Test
  @DisplayName("매니저는 유효한 CSRF 토큰으로도 권한을 부여하거나 회수할 수 없다")
  void managerCannotGrantOrRevokeManagerRole() throws Exception {
    var admin = loginWithCsrf(LOGIN_ID);
    long managerGuestId = createGuest();
    assertRoleChange(changeRole(admin, managerGuestId, GuestRole.MANAGER, "운영 지원"),
        managerGuestId, GuestRole.MANAGER);
    var manager = loginWithCsrf(provisionManagerCredentials(managerGuestId));
    long targetGuestId = createGuest();

    assertError(changeRole(manager, targetGuestId, GuestRole.MANAGER, "권한 부여 시도"), 403);
    assertThat(operatorAccounts.findByGuestId(targetGuestId)).isEmpty();
    assertThat(auditsFor(targetGuestId)).isEmpty();

    assertRoleChange(changeRole(admin, targetGuestId, GuestRole.MANAGER, "업무 배정"),
        targetGuestId, GuestRole.MANAGER);
    assertError(changeRole(manager, targetGuestId, GuestRole.USER, "권한 회수 시도"), 403);
    assertThat(operatorAccounts.findByGuestId(targetGuestId).orElseThrow().isEnabled()).isTrue();
    assertThat(auditsFor(targetGuestId)).extracting(OperatorRoleAudit::getReason)
        .containsExactly("업무 배정");
  }

  @Test
  @DisplayName("감사 이력 저장이 실패하면 매니저 권한 변경을 롤백하고 기존 세션을 보존한다")
  void failedAuditInsertPreservesManagerRoleAndSession() throws Exception {
    long guestId = createGuest();
    var admin = loginWithCsrf(LOGIN_ID);
    assertRoleChange(changeRole(admin, guestId, GuestRole.MANAGER, "업무 배정"), guestId,
        GuestRole.MANAGER);
    String managerCookie = loginAsOperator(provisionManagerCredentials(guestId));
    var before = operatorAccounts.findByGuestId(guestId).orElseThrow();
    assertOperator(getMe(managerCookie), before.getOperatorId(), OperatorRole.MANAGER);

    // 이 게스트의 회수 감사 이력만 거부해 실제 INSERT 실패를 발생시킨다.
    jdbcTemplate.execute("""
        ALTER TABLE operator_role_audit
        ADD CONSTRAINT test_reject_role_revocation
        CHECK (guest_id <> %d OR new_role <> 'USER')
        """.formatted(guestId));
    try {
      assertError(changeRole(admin, guestId, GuestRole.USER, "업무 종료"), 500);

      var after = operatorAccounts.findByGuestId(guestId).orElseThrow();
      assertThat(after.isEnabled()).isTrue();
      assertThat(after.getSessionVersion()).isEqualTo(before.getSessionVersion());
      assertThat(auditsFor(guestId)).extracting(OperatorRoleAudit::getReason)
          .containsExactly("업무 배정");
      assertOperator(getMe(managerCookie), before.getOperatorId(), OperatorRole.MANAGER);
    } finally {
      jdbcTemplate.execute("ALTER TABLE operator_role_audit DROP CONSTRAINT test_reject_role_revocation");
    }
  }

  private long createGuest() {
    Guest guest = Guest.create(null, null, null);
    guest.assignToken(UUID.randomUUID().toString());
    return guestRepository.saveAndFlush(guest).getGuestId();
  }

  private String provisionManagerCredentials(long guestId) {
    // 매니저 권한 부여와 별도로 발급된 운영 로그인 정보를 테스트에서 준비한다.
    String loginId = "test-manager-" + guestId;
    assertThat(jdbcTemplate.update("""
        UPDATE operator_account SET login_id = ?, password_hash = ? WHERE guest_id = ?
        """, loginId, passwordEncoder.encode(PASSWORD), guestId)).isEqualTo(1);
    return loginId;
  }

  private List<OperatorRoleAudit> auditsFor(long guestId) {
    return roleAudits.findAll(Sort.by("id")).stream()
        .filter(audit -> audit.getGuestId().equals(guestId))
        .toList();
  }

  private CsrfSession loginWithCsrf(String loginId) throws Exception {
    String cookie = loginAsOperator(loginId);
    return new CsrfSession(cookie, csrfTokenFor(cookie));
  }

  private String loginAsOperator() throws Exception {
    return loginAsOperator(LOGIN_ID);
  }

  private String loginAsOperator(String loginId) throws Exception {
    var session = newCsrfSession();
    var response = login(session.cookie(), session.token(), loginId, PASSWORD);
    assertThat(response.statusCode()).isEqualTo(204);
    return cookieValue(adminSetCookie(response));
  }

  private CsrfSession newCsrfSession() throws Exception {
    var response = send(request(AUTH_PATH + "/csrf"));
    return new CsrfSession(cookieValue(adminSetCookie(response)), readCsrfToken(response));
  }

  private String csrfTokenFor(String cookie) throws Exception {
    return readCsrfToken(send(request(AUTH_PATH + "/csrf").header("Cookie", cookie)));
  }

  private String readCsrfToken(HttpResponse<String> response) {
    assertThat(response.statusCode()).isEqualTo(200);
    var data = objectMapper.readTree(response.body()).path("data");
    assertThat(data.path("headerName").asString()).isEqualTo(CSRF_HEADER);
    String token = data.path("token").asString();
    assertThat(token).isNotBlank();
    return token;
  }

  private HttpResponse<String> login(String cookie, String token, String password) throws Exception {
    return login(cookie, token, LOGIN_ID, password);
  }

  private HttpResponse<String> login(String cookie, String token, String loginId, String password)
      throws Exception {
    String body = objectMapper.writeValueAsString(Map.of("loginId", loginId, "password", password));
    var request = request(AUTH_PATH + "/login")
        .header("Content-Type", "application/json")
        .header("Cookie", cookie)
        .POST(HttpRequest.BodyPublishers.ofString(body));
    if (token != null) {
      request.header(CSRF_HEADER, token);
    }
    return send(request);
  }

  private HttpResponse<String> getMe(String cookie) throws Exception {
    return send(request(AUTH_PATH + "/me").header("Cookie", cookie));
  }

  private HttpResponse<String> changeRole(CsrfSession session, long guestId, GuestRole role,
      String reason) throws Exception {
    String body = objectMapper.writeValueAsString(Map.of("role", role.name(), "reason", reason));
    return send(request("/api/v1/admin/guests/" + guestId + "/role")
        .header("Content-Type", "application/json")
        .header("Cookie", session.cookie())
        .header(CSRF_HEADER, session.token())
        .method("PATCH", HttpRequest.BodyPublishers.ofString(body)));
  }

  private HttpResponse<String> logout(String cookie, String token) throws Exception {
    var request = request(AUTH_PATH + "/logout")
        .header("Cookie", cookie)
        .POST(HttpRequest.BodyPublishers.noBody());
    if (token != null) {
      request.header(CSRF_HEADER, token);
    }
    return send(request);
  }

  private HttpRequest.Builder request(String path) {
    return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
        .timeout(Duration.ofSeconds(10));
  }

  private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private String adminSetCookie(HttpResponse<String> response) {
    return response.headers().allValues("Set-Cookie").stream()
        .filter(header -> header.startsWith(COOKIE_NAME + "="))
        .findFirst()
        .orElseThrow();
  }

  private String cookieValue(String setCookie) {
    return setCookie.split(";", 2)[0];
  }

  private void assertError(HttpResponse<String> response, int status) {
    assertThat(response.statusCode()).isEqualTo(status);
    assertThat(objectMapper.readTree(response.body()).path("code").asInt()).isEqualTo(status);
  }

  private void assertOperator(HttpResponse<String> response, long id, OperatorRole role) {
    assertThat(response.statusCode()).isEqualTo(200);
    var data = objectMapper.readTree(response.body()).path("data");
    assertThat(data.path("operatorId").asLong()).isEqualTo(id);
    assertThat(data.path("role").asString()).isEqualTo(role.name());
  }

  private void assertRoleChange(HttpResponse<String> response, long guestId, GuestRole role) {
    assertThat(response.statusCode()).isEqualTo(200);
    var data = objectMapper.readTree(response.body()).path("data");
    assertThat(data.path("guestId").asLong()).isEqualTo(guestId);
    assertThat(data.path("role").asString()).isEqualTo(role.name());
  }

  private record CsrfSession(String cookie, String token) {
  }
}
