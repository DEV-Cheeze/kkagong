package kkagong.be.global.security;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.util.Optional;
import kkagong.be.domain.admin.repository.IpBlockRepository;
import kkagong.be.domain.guest.oauth.GuestOAuthLinkController;
import kkagong.be.domain.guest.oauth.GuestOAuthLoginController;
import kkagong.be.domain.guest.oauth.GuestOAuthSignupController;
import kkagong.be.domain.guest.service.AuthService;
import kkagong.be.domain.sanction.service.GuestRestrictionService;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import tools.jackson.databind.ObjectMapper;

@EnableWebSecurity
@Configuration
@RequiredArgsConstructor
public class SecurityConfig {

  private static final String MANAGER_ACTIVATION_PATH = "/api/v1/guests/me/manager-activation";
  private static final String INQUIRY_ATTACHMENT_PATH = "/api/v1/inquiries/{inquiryId}/attachments/{attachmentId}";
  private static final String NOTICES_PATH = "/api/v1/notices";
  private static final String NOTICE_PATH = NOTICES_PATH + "/{noticeId}";
  private static final String NOTICE_LIKE_PATH = NOTICE_PATH + "/like";
  private static final String NOTIFICATIONS_PATH = "/api/v1/notifications";
  private static final String FOCUS_HISTORY_PATH = "/api/v1/guests/me/focus-history";
  private static final String COMPLETION_CALENDAR_PATH = "/api/v1/todos/completion-records/calendar";
  private static final String PARTICIPANT_PROFILE_PATH = "/api/v1/rooms/{roomId}/participants/{participationId}/profile";

  private final AuthService authService;

  @Bean
  public PasswordEncoder passwordEncoder() {
    return PasswordEncoderFactories.createDelegatingPasswordEncoder();
  }

  @Bean
  public RoleHierarchy roleHierarchy(){
    return RoleHierarchyImpl
        .withDefaultRolePrefix()
        .role("ADMIN").implies("MANAGER")
        .role("MANAGER").implies("USER")
        .build();
  }

  @Bean
  SecurityFilterChain filterChain(HttpSecurity http, ObjectMapper objectMapper, AuthService authService,
      ClientIpResolver clientIpResolver, Optional<IpBlockRepository> ipBlocks, Clock clock,
      GuestRestrictionService restrictions) throws Exception {
    RequestMatcher managerActivationRequest = PathPatternRequestMatcher.withDefaults()
        .matcher(HttpMethod.POST, MANAGER_ACTIVATION_PATH);
    http
        .cors(cors -> {})
        // 게스트 체인에서 운영 자격 증명을 등록하는 요청에만 CSRF 검증을 적용한다.
        .csrf(csrf -> csrf.requireCsrfProtectionMatcher(managerActivationRequest)
            .csrfTokenRepository(managerActivationCsrfTokens()))
        .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        // 게스트 쿠키 인증과 요청 처리 전에 IP 차단을 적용한다.
        .addFilterBefore(new GuestIpBlockFilter(clientIpResolver, ipBlocks, clock, objectMapper), CsrfFilter.class)
        .addFilterBefore(new ExceptionHandlerFilter(objectMapper), GuestIpBlockFilter.class)
        .addFilterBefore(new GuestAuthenticationFilter(authService), UsernamePasswordAuthenticationFilter.class)
        // 전체 서비스 제한은 쿠키 인증으로 확정한 게스트 ID로 판정한다.
        .addFilterAfter(new GuestServiceRestrictionFilter(restrictions, objectMapper), GuestAuthenticationFilter.class)

        .authorizeHttpRequests(auth -> auth
            .requestMatchers(HttpMethod.POST, "/api/v1/guests/me").authenticated()
            .requestMatchers(MANAGER_ACTIVATION_PATH, MANAGER_ACTIVATION_PATH + "/csrf").authenticated()
            // 계정 연동을 시작할 때와 구글에서 돌아왔을 때 모두 게스트 쿠키를 검증한다.
            .requestMatchers(GuestOAuthLinkController.START_PATH, GuestOAuthLinkController.CALLBACK_PATH)
                .authenticated()
            .requestMatchers(HttpMethod.POST, GuestOAuthLoginController.START_PATH).permitAll()
            .requestMatchers(HttpMethod.POST, GuestOAuthSignupController.SIGNUP_PATH).permitAll()
            .requestMatchers(HttpMethod.GET, GuestOAuthLoginController.CALLBACK_PATH).permitAll()
            // MVC가 GET과 같은 컨트롤러를 호출하는 HEAD는 로그인 콜백으로 처리하지 않는다.
            .requestMatchers(HttpMethod.HEAD, GuestOAuthLoginController.CALLBACK_PATH).denyAll()
            // 전체 자료 삭제도 게스트 쿠키 인증을 통과한 요청만 허용한다.
            .requestMatchers(HttpMethod.DELETE, "/api/v1/guests/me").authenticated()
            // IP 차단 예외인 문의 접수와 조회에도 게스트 쿠키 인증을 요구한다.
            .requestMatchers(HttpMethod.POST, "/api/v1/inquiries").authenticated()
            .requestMatchers(GuestIpBlockFilter.INQUIRY_READ).authenticated()
            // 신고 접수는 게스트 쿠키 인증을 거친 뒤 같은 방 참여 여부를 확인한다.
            .requestMatchers(HttpMethod.POST, "/api/v1/reports").authenticated()
            // 첨부 경로는 일반 IP 차단을 거친 뒤 GET과 HEAD 모두 쿠키 인증을 요구한다.
            .requestMatchers(HttpMethod.GET, INQUIRY_ATTACHMENT_PATH).authenticated()
            .requestMatchers(HttpMethod.HEAD, INQUIRY_ATTACHMENT_PATH).authenticated()
            // 공지 읽기는 쿠키 없이 허용하되 게스트 인증과 기존 IP 차단·서비스 제한 필터를 거친다.
            .requestMatchers(HttpMethod.GET, NOTICES_PATH, NOTICE_PATH).permitAll()
            .requestMatchers(HttpMethod.HEAD, NOTICES_PATH, NOTICE_PATH).permitAll()
            .requestMatchers(HttpMethod.PUT, NOTICE_PATH + "/read").permitAll()
            // 좋아요 등록·취소에는 기존 접근 제한과 게스트 쿠키 인증을 모두 적용한다.
            .requestMatchers(HttpMethod.PUT, NOTICE_LIKE_PATH).authenticated()
            .requestMatchers(HttpMethod.DELETE, NOTICE_LIKE_PATH).authenticated()
            .requestMatchers(HttpMethod.GET, NOTIFICATIONS_PATH, NOTIFICATIONS_PATH + "/unread-count").authenticated()
            .requestMatchers(HttpMethod.HEAD, NOTIFICATIONS_PATH, NOTIFICATIONS_PATH + "/unread-count").authenticated()
            .requestMatchers(HttpMethod.PUT, NOTIFICATIONS_PATH + "/{notificationId}/read").authenticated()
            .requestMatchers(HttpMethod.GET, "/api/v1/guests/me/focus-summary", FOCUS_HISTORY_PATH).authenticated()
            .requestMatchers(HttpMethod.HEAD, "/api/v1/guests/me/focus-summary", FOCUS_HISTORY_PATH).authenticated()
            .requestMatchers(HttpMethod.GET, "/api/v1/guests/me/sound-settings").authenticated()
            .requestMatchers(HttpMethod.HEAD, "/api/v1/guests/me/sound-settings").authenticated()
            .requestMatchers(HttpMethod.PATCH, "/api/v1/guests/me/sound-settings/{soundCode}").authenticated()
            .requestMatchers(HttpMethod.PATCH, "/api/v1/guests/me/audio-settings").authenticated()
            .requestMatchers(HttpMethod.GET, "/api/v1/guests/me/music-settings").authenticated()
            .requestMatchers(HttpMethod.HEAD, "/api/v1/guests/me/music-settings").authenticated()
            .requestMatchers(HttpMethod.PATCH, "/api/v1/guests/me/music-settings").authenticated()
            .requestMatchers(HttpMethod.PATCH, "/api/v1/guests/me/profile").authenticated()
            .requestMatchers(HttpMethod.PATCH, "/api/v1/guests/me/timer-settings").authenticated()
            .requestMatchers(HttpMethod.PATCH, "/api/v1/guests/me/display-settings").authenticated()
            .requestMatchers(HttpMethod.POST, "/api/v1/timer/actions").authenticated()
            .requestMatchers(HttpMethod.GET, "/api/v1/timer").authenticated()
            .requestMatchers(HttpMethod.HEAD, "/api/v1/timer").authenticated()
            // 할 일 조회·등록·수정은 쿠키로 인증된 게스트에게 허용한다.
            .requestMatchers(HttpMethod.GET, "/api/v1/todos").authenticated()
            .requestMatchers(HttpMethod.HEAD, "/api/v1/todos").authenticated()
            .requestMatchers(HttpMethod.GET, "/api/v1/todos/completion-records", COMPLETION_CALENDAR_PATH).authenticated()
            .requestMatchers(HttpMethod.HEAD, "/api/v1/todos/completion-records", COMPLETION_CALENDAR_PATH).authenticated()
            .requestMatchers(HttpMethod.POST, "/api/v1/todos").authenticated()
            .requestMatchers(HttpMethod.PATCH, "/api/v1/todos/order").authenticated()
            .requestMatchers(HttpMethod.PATCH, "/api/v1/todos/{todoId}").authenticated()
            .requestMatchers(HttpMethod.PATCH, "/api/v1/todos/{todoId}/planned-date").authenticated()
            .requestMatchers(HttpMethod.PUT, "/api/v1/todos/current").authenticated()
            .requestMatchers(HttpMethod.PUT, "/api/v1/todos/{todoId}/completion").authenticated()
            .requestMatchers(HttpMethod.DELETE, "/api/v1/todos/{todoId}/completion").authenticated()
            .requestMatchers(HttpMethod.DELETE, "/api/v1/todos/current").authenticated()
            .requestMatchers(HttpMethod.DELETE, "/api/v1/todos/{todoId}").authenticated()
            .requestMatchers(HttpMethod.GET, "/api/v1/rooms/me").authenticated()
            .requestMatchers(HttpMethod.HEAD, "/api/v1/rooms/me").authenticated()
            .requestMatchers(HttpMethod.PATCH, "/api/v1/rooms/me/seat", "/api/v1/rooms/me/table-prop",
                "/api/v1/rooms/me/coffee").authenticated()
            .requestMatchers(HttpMethod.POST, "/api/v1/rooms/me/coffee-orders", "/api/v1/rooms/me/cheer-notes").authenticated()
            .requestMatchers(HttpMethod.DELETE, "/api/v1/rooms/me").authenticated()
            // 방 상태의 GET과 HEAD는 쿠키 인증을 거친 뒤 컨트롤러에서 방 배정을 확인한다.
            .requestMatchers(HttpMethod.GET, "/api/v1/rooms/{roomId}/state", PARTICIPANT_PROFILE_PATH).authenticated()
            .requestMatchers(HttpMethod.HEAD, "/api/v1/rooms/{roomId}/state", PARTICIPANT_PROFILE_PATH).authenticated()
            .requestMatchers(HttpMethod.GET, "/ws-stomp").authenticated()
            .anyRequest().permitAll()
        )

        .exceptionHandling(handling -> handling
            .authenticationEntryPoint((request, response, ex) ->
                writeError(response, ErrorCode.UNAUTHORIZED, objectMapper))
            .accessDeniedHandler((request, response, ex) ->
                writeError(response, ErrorCode.FORBIDDEN, objectMapper)));

    return http.build();
  }

  private CookieCsrfTokenRepository managerActivationCsrfTokens() {
    // 호스트에 한정된 쿠키를 쓰고 헤더에 넣을 토큰은 인증된 조회 응답으로 제공한다.
    var tokens = new CookieCsrfTokenRepository();
    tokens.setCookieName("__Host-MANAGER_ACTIVATION_CSRF");
    tokens.setHeaderName("X-CSRF-TOKEN");
    tokens.setCookieCustomizer(cookie -> cookie.path("/").secure(true).httpOnly(true).sameSite("Lax"));
    return tokens;
  }

  private void writeError(HttpServletResponse response, ErrorCode errorCode, ObjectMapper objectMapper)
      throws IOException {
    response.setContentType("application/json;charset=UTF-8");
    response.setStatus(errorCode.getHttpStatus().value());
    objectMapper.writeValue(response.getOutputStream(), ApiResponse.error(errorCode));
  }
}
