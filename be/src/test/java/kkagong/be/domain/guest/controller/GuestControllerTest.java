package kkagong.be.domain.guest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import kkagong.be.domain.guest.dto.GuestProfile;
import kkagong.be.domain.guest.dto.GuestSettings;
import kkagong.be.domain.guest.dto.request.GuestSignUpRequest;
import kkagong.be.domain.guest.dto.response.GuestMeResponse;
import kkagong.be.domain.guest.enums.CharacterType;
import kkagong.be.domain.guest.enums.DrinkType;
import kkagong.be.domain.guest.enums.WorkPose;
import kkagong.be.domain.guest.service.FocusSummaryService;
import kkagong.be.domain.guest.service.GuestDeletionService;
import kkagong.be.domain.guest.service.GuestService;
import kkagong.be.domain.guest.service.GuestService.IssuedSession;
import kkagong.be.domain.guest.service.GuestService.VisitRenewal;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(MockitoExtension.class)
class GuestControllerTest {

  private static final String SIGN_UP_URL = "/api/v1/guests/signup";
  private static final String ME_URL = "/api/v1/guests/me";
  private static final long AUTHENTICATED_GUEST_ID = 42L;
  private static final String COOKIE_NAME = "guestId";
  private static final String TOKEN = "a".repeat(64);
  private static final int COOKIE_MAX_AGE = 30 * 24 * 60 * 60;

  @Mock
  private GuestService guestService;

  @Mock
  private FocusSummaryService focusSummaryService;

  @Mock
  private GuestDeletionService guestDeletionService;

  @Captor
  private ArgumentCaptor<GuestSignUpRequest> requestCaptor;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.standaloneSetup(
            new GuestController(guestService, focusSummaryService, guestDeletionService))
        .setControllerAdvice(new GlobalExceptionHandler())
        .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
        .build();
  }

  @AfterEach
  void clearAuthentication() {
    SecurityContextHolder.clearContext();
  }

  @Test
  @DisplayName("재방문은 인증된 게스트의 정보를 반환하고 최종 만료에 맞춰 기존 토큰 쿠키를 갱신한다")
  void authenticatedMeReturnsGuestAndRefreshesOriginalCookie() throws Exception {
    authenticateGuest();
    GuestMeResponse guestMe = new GuestMeResponse(
        new GuestProfile("재방문게스트", CharacterType.Default_Female, DrinkType.CafeLatte_ICE),
        new GuestSettings(2700, 480, 1200, true, false, WorkPose.READING, false, true, true),
        Long.toString(AUTHENTICATED_GUEST_ID), "아이스 카페라떼", List.of("GOOGLE"));
    Instant expiresAt = Instant.now().plus(Duration.ofDays(45));
    when(guestService.getMeAndRenewVisit(AUTHENTICATED_GUEST_ID, TOKEN))
        .thenReturn(new VisitRenewal(guestMe, expiresAt));

    Instant requestStartedAt = Instant.now();
    mockMvc.perform(post(ME_URL).secure(true)
            .param("guestId", "99")
            .cookie(new Cookie(COOKIE_NAME, TOKEN)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.code").value(200))
        .andExpect(jsonPath("$.data.guestProfile.nickname").value("재방문게스트"))
        .andExpect(jsonPath("$.data.userId").value(Long.toString(AUTHENTICATED_GUEST_ID)))
        .andExpect(jsonPath("$.data.coffeeName").value("아이스 카페라떼"))
        .andExpect(jsonPath("$.data.linkedProviders[0]").value("GOOGLE"))
        .andExpect(jsonPath("$.data.guestSettings.focusSeconds").value(2700))
        .andExpect(cookie().value(COOKIE_NAME, TOKEN))
        .andExpect(result -> {
          long maxAge = result.getResponse().getCookie(COOKIE_NAME).getMaxAge();
          assertThat(maxAge).isBetween(Duration.between(Instant.now(), expiresAt).getSeconds(),
              Duration.between(requestStartedAt, expiresAt).getSeconds());
        })
        .andExpect(cookie().path(COOKIE_NAME, "/"))
        .andExpect(cookie().httpOnly(COOKIE_NAME, true))
        .andExpect(cookie().secure(COOKIE_NAME, true))
        .andExpect(result -> assertThat(result.getResponse().getCookie(COOKIE_NAME)
            .getAttribute("SameSite")).isEqualTo("Lax"));

    verify(guestService).getMeAndRenewVisit(AUTHENTICATED_GUEST_ID, TOKEN);
  }

  @Test
  @DisplayName("재방문 갱신이 실패하면 오류 응답을 반환하고 인증 쿠키를 갱신하지 않는다")
  void failedMeDoesNotRefreshCookie() throws Exception {
    authenticateGuest();
    when(guestService.getMeAndRenewVisit(AUTHENTICATED_GUEST_ID, TOKEN))
        .thenThrow(new DataAccessResourceFailureException("방문 갱신 실패"));

    mockMvc.perform(post(ME_URL).secure(true).cookie(new Cookie(COOKIE_NAME, TOKEN)))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.code").value(500))
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("validRequests")
  @DisplayName("유효한 가입 요청은 서비스에 전달되고 204와 빈 본문, 30일 인증 쿠키를 반환한다")
  void validRequestReturnsNoContentAndCookie(
      String scenario, String json, GuestSignUpRequest expectedRequest) throws Exception {
    Instant expiresAt = stubIssuedSession();
    Instant startedAt = Instant.now();

    postJson(json)
        .andExpect(status().isNoContent())
        .andExpect(content().string(""))
        .andExpect(cookie().value(COOKIE_NAME, TOKEN))
        .andExpect(result -> assertThat((long) result.getResponse().getCookie(COOKIE_NAME).getMaxAge())
            .isBetween(Duration.between(Instant.now(), expiresAt).getSeconds(),
                Duration.between(startedAt, expiresAt).getSeconds()))
        .andExpect(cookie().path(COOKIE_NAME, "/"))
        .andExpect(cookie().httpOnly(COOKIE_NAME, true));

    verify(guestService).guestSignUpWithSession(requestCaptor.capture());
    assertThat(requestCaptor.getValue()).isEqualTo(expectedRequest);
  }

  private static Stream<Arguments> validRequests() {
    return Stream.of(
        Arguments.of("모든 프로필 지정", """
            {
              "nickname": "공부하는사람",
              "characterType": "Default_Female",
              "drinkType": "CafeLatte_ICE"
            }
            """, new GuestSignUpRequest(
            "공부하는사람", CharacterType.Default_Female, DrinkType.CafeLatte_ICE)),
        Arguments.of("프로필 필드 생략", "{}",
            new GuestSignUpRequest(null, null, null)),
        Arguments.of("프로필 필드에 null 지정", """
            {"nickname":null,"characterType":null,"drinkType":null}
            """, new GuestSignUpRequest(null, null, null)),
        Arguments.of("닉네임 길이 하한 1자", """
            {"nickname":"가"}
            """, new GuestSignUpRequest("가", null, null)),
        Arguments.of("닉네임 길이 상한 12자", """
            {"nickname":"123456789012"}
            """, new GuestSignUpRequest("123456789012", null, null))
    );
  }

  @ParameterizedTest
  @ValueSource(strings = {
      " 123456789012",
      "123456789012 ",
      " 123456789012 "
  })
  @DisplayName("원문이 12자를 넘어도 앞뒤 공백 제거 후 12자인 닉네임은 가입을 허용한다")
  void nicknameAtMaxLengthAfterTrimmingIsAccepted(String nickname) throws Exception {
    stubIssuedSession();

    postJson("""
        {"nickname":"%s"}
        """.formatted(nickname))
        .andExpect(status().isNoContent())
        .andExpect(content().string(""))
        .andExpect(cookie().value(COOKIE_NAME, TOKEN));

    verify(guestService).guestSignUpWithSession(any(GuestSignUpRequest.class));
  }

  @Test
  @DisplayName("HTTPS 가입 응답의 인증 쿠키에는 Secure 속성이 있어야 한다")
  void httpsSignUpUsesSecureCookie() throws Exception {
    stubIssuedSession();

    postJson("{}")
        .andExpect(status().isNoContent())
        .andExpect(content().string(""))
        .andExpect(cookie().value(COOKIE_NAME, TOKEN))
        .andExpect(cookie().secure(COOKIE_NAME, true));
  }

  @Test
  @DisplayName("인증 쿠키의 SameSite를 명시하고 None이면 Secure도 함께 설정한다")
  void authenticationCookieHasExplicitSameSitePolicy() throws Exception {
    stubIssuedSession();

    postJson("{}")
        .andExpect(status().isNoContent())
        .andExpect(content().string(""))
        .andExpect(result -> {
          Cookie authenticationCookie = result.getResponse().getCookie(COOKIE_NAME);
          assertThat(authenticationCookie).isNotNull();
          String sameSite = authenticationCookie.getAttribute("SameSite");
          assertThat(sameSite).isNotBlank();
          assertThat(sameSite.toLowerCase(Locale.ROOT)).isIn("lax", "strict", "none");
          if (sameSite.equalsIgnoreCase("None")) {
            assertThat(authenticationCookie.getSecure()).isTrue();
          }
        });
  }

  @Test
  @DisplayName("닉네임이 13자면 400을 반환하고 서비스 호출과 인증 쿠키 발급을 하지 않는다")
  void tooLongNicknameIsRejectedBeforeCallingService() throws Exception {
    postJson("""
        {"nickname":"%s"}
        """.formatted("a".repeat(13)))
        .andExpect(status().isBadRequest())
        .andExpect(cookie().doesNotExist(COOKIE_NAME));

    verifyNoInteractions(guestService);
  }

  @ParameterizedTest(name = "지원하지 않는 {0}")
  @CsvSource({
      "characterType, UNKNOWN_CHARACTER",
      "drinkType, UNKNOWN_DRINK"
  })
  @DisplayName("정의되지 않은 프로필 타입은 400으로 거부하고 서비스를 호출하지 않는다")
  void unknownEnumValueIsRejected(String field, String value) throws Exception {
    postJson("""
        {"%s":"%s"}
        """.formatted(field, value))
        .andExpect(status().isBadRequest())
        .andExpect(cookie().doesNotExist(COOKIE_NAME));

    verifyNoInteractions(guestService);
  }

  @Test
  @DisplayName("잘못된 JSON은 400으로 거부하고 서비스를 호출하지 않는다")
  void malformedJsonIsRejected() throws Exception {
    postJson("{")
        .andExpect(status().isBadRequest())
        .andExpect(cookie().doesNotExist(COOKIE_NAME));

    verifyNoInteractions(guestService);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "null"})
  @DisplayName("요청 본문이 없거나 null이면 400으로 거부하고 서비스를 호출하지 않는다")
  void missingRequestBodyIsRejected(String body) throws Exception {
    postJson(body)
        .andExpect(status().isBadRequest())
        .andExpect(cookie().doesNotExist(COOKIE_NAME));

    verifyNoInteractions(guestService);
  }

  @Test
  @DisplayName("지원하지 않는 Content-Type은 415로 거부한다")
  void unsupportedContentTypeIsRejected() throws Exception {
    mockMvc.perform(post(SIGN_UP_URL)
            .secure(true)
            .contentType(MediaType.TEXT_PLAIN)
            .content("nickname=test"))
        .andExpect(status().isUnsupportedMediaType())
        .andExpect(cookie().doesNotExist(COOKIE_NAME));

    verifyNoInteractions(guestService);
  }

  @Test
  @DisplayName("가입 URL에 GET 요청을 보내면 405를 반환하고 인증 쿠키를 발급하지 않는다")
  void unsupportedHttpMethodIsRejected() throws Exception {
    mockMvc.perform(get(SIGN_UP_URL))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(cookie().doesNotExist(COOKIE_NAME));

    verifyNoInteractions(guestService);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("serviceFailures")
  @DisplayName("서비스 실패 시 오류 HTTP 상태와 ApiResponse를 반환하고 인증 쿠키를 발급하지 않는다")
  void serviceFailureReturnsErrorWithoutCookie(
      String scenario, RuntimeException failure, int expectedStatus, String expectedMessage)
      throws Exception {
    when(guestService.guestSignUpWithSession(any(GuestSignUpRequest.class))).thenThrow(failure);

    postJson("{}")
        .andExpect(status().is(expectedStatus))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value(expectedStatus))
        .andExpect(jsonPath("$.message").value(expectedMessage))
        .andExpect(jsonPath("$.data").value(nullValue()))
        .andExpect(cookie().doesNotExist(COOKIE_NAME))
        .andExpect(content().string(not(containsString(TOKEN))))
        .andExpect(content().string(not(containsString("internal-test-detail"))));

    verify(guestService).guestSignUpWithSession(new GuestSignUpRequest(null, null, null));
  }

  private Instant stubIssuedSession() {
    Instant expiresAt = Instant.now().plusSeconds(COOKIE_MAX_AGE);
    when(guestService.guestSignUpWithSession(any(GuestSignUpRequest.class)))
        .thenReturn(new IssuedSession(TOKEN, expiresAt));
    return expiresAt;
  }

  private static Stream<Arguments> serviceFailures() {
    return Stream.of(
        Arguments.of("도메인 검증 실패",
            new ErrorException(ErrorCode.NICKNAME_TOO_LONG),
            400, "닉네임은 12글자 이하여야합니다."),
        Arguments.of("DB 저장 실패",
            new DataIntegrityViolationException("internal-test-detail"),
            500, "서버 오류가 발생했습니다. 잠시 후 다시 시도해 주세요."),
        Arguments.of("토큰 발급 실패",
            new IllegalStateException("internal-test-detail"),
            500, "서버 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.")
    );
  }

  private void authenticateGuest() {
    var context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
        AUTHENTICATED_GUEST_ID, null, List.of()));
    SecurityContextHolder.setContext(context);
  }

  private ResultActions postJson(String json) throws Exception {
    return mockMvc.perform(post(SIGN_UP_URL)
        .secure(true)
        .contentType(MediaType.APPLICATION_JSON)
        .content(json));
  }
}
