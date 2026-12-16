package kkagong.be.global.security;

import jakarta.servlet.SessionCookieConfig;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import kkagong.be.domain.admin.entity.OperatorAccount;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.response.ApiResponse;
import org.springframework.boot.web.server.Cookie.SameSite;
import org.springframework.boot.web.server.autoconfigure.ServerProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.RegisterSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
public class AdminSecurityConfig {

  private static final String INQUIRY_ATTACHMENT_PATH = "/api/v1/admin/inquiries/{inquiryId}/attachments/{attachmentId}";
  private static final String INQUIRY_ASSIGNEE_PATH = "/api/v1/admin/inquiries/{inquiryId}/assignee";
  private static final String INQUIRY_ASSIGNEE_CANDIDATES_PATH = "/api/v1/admin/inquiries/assignee-candidates";
  private static final String RETENTION_PROPOSALS_PATH = "/api/v1/admin/retention-proposals";
  private static final String NOTICES_PATH = "/api/v1/admin/notices";
  private static final String NOTICE_PATH = NOTICES_PATH + "/{noticeId}";

  @Bean
  @Order(1)
  SecurityFilterChain adminFilterChain(HttpSecurity http, ObjectMapper objectMapper,
      HttpSessionSecurityContextRepository operatorSecurityContextRepository,
      HttpSessionCsrfTokenRepository operatorCsrfTokenRepository, ServerProperties serverProperties,
      OperatorAccountRepository operatorAccounts, OperatorSessionRegistry operatorSessions) throws Exception {
    SameSite sameSite = serverProperties.getServlet().getSession().getCookie().getSameSite();
    AuthenticationEntryPoint unauthorized = (request, response, exception) ->
        writeError(response, ErrorCode.UNAUTHORIZED, objectMapper);
    // 운영 API에는 게스트 체인보다 먼저 운영 세션과 CSRF 검증을 적용한다.
    return http
        .securityMatcher("/api/v1/admin/**")
        .cors(Customizer.withDefaults())
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
        .securityContext(context -> context.securityContextRepository(operatorSecurityContextRepository))
        .csrf(csrf -> csrf.csrfTokenRepository(operatorCsrfTokenRepository))
        .addFilterBefore(new OperatorSessionFilter(operatorAccounts, operatorSessions,
            operatorSecurityContextRepository, unauthorized), CsrfFilter.class)
        .requestCache(AbstractHttpConfigurer::disable)
        .logout(logout -> logout
            // CSRF 검증을 통과한 POST에서 세션과 인증 정보를 폐기한다.
            .logoutUrl("/api/v1/admin/auth/logout")
            .logoutSuccessHandler((request, response, authentication) ->
                completeLogout(request, response, sameSite)))
        .authorizeHttpRequests(auth -> auth
            // CSRF 조회와 로그인은 인증 전에 접근할 수 있으며, 로그인 POST도 CSRF 검증을 거친다.
            .requestMatchers(HttpMethod.GET, "/api/v1/admin/auth/csrf").permitAll()
            .requestMatchers(HttpMethod.POST, "/api/v1/admin/auth/login").permitAll()
            // 본인 정보 조회에는 인증된 관리자 또는 매니저 세션이 필요하다.
            .requestMatchers(HttpMethod.GET, "/api/v1/admin/auth/me").hasAnyRole("ADMIN", "MANAGER")
            .requestMatchers(HttpMethod.HEAD, "/api/v1/admin/auth/me").hasAnyRole("ADMIN", "MANAGER")
            // 공지 관리에는 관리자 세션을 사용하고 POST·PATCH·DELETE에 운영 CSRF 검증을 적용한다.
            .requestMatchers(HttpMethod.GET, NOTICES_PATH, NOTICE_PATH).hasRole("ADMIN")
            .requestMatchers(HttpMethod.HEAD, NOTICES_PATH, NOTICE_PATH).hasRole("ADMIN")
            .requestMatchers(HttpMethod.POST, NOTICES_PATH).hasRole("ADMIN")
            .requestMatchers(HttpMethod.PATCH, NOTICE_PATH, NOTICE_PATH + "/status").hasRole("ADMIN")
            .requestMatchers(HttpMethod.DELETE, NOTICE_PATH).hasRole("ADMIN")
            // 후보 경로가 문의 상세의 경로 변수에도 일치하므로 관리자 전용 규칙을 먼저 검사한다.
            .requestMatchers(HttpMethod.GET, INQUIRY_ASSIGNEE_CANDIDATES_PATH).hasRole("ADMIN")
            .requestMatchers(HttpMethod.HEAD, INQUIRY_ASSIGNEE_CANDIDATES_PATH).hasRole("ADMIN")
            // 관리자·매니저 세션을 확인하고, 상세와 첨부 조회는 서비스에서 현재 담당자를 검사한다.
            .requestMatchers(HttpMethod.GET, "/api/v1/admin/inquiries", "/api/v1/admin/inquiries/{inquiryId}",
                INQUIRY_ATTACHMENT_PATH)
                .hasAnyRole("ADMIN", "MANAGER")
            .requestMatchers(HttpMethod.HEAD, "/api/v1/admin/inquiries", "/api/v1/admin/inquiries/{inquiryId}",
                INQUIRY_ATTACHMENT_PATH)
                .hasAnyRole("ADMIN", "MANAGER")
            // 신고 조회에는 운영 세션을 적용하고, 상세에서는 서비스가 현재 담당자 여부를 확인한다.
            .requestMatchers(HttpMethod.GET, "/api/v1/admin/reports", "/api/v1/admin/reports/{reportId}")
                .hasAnyRole("ADMIN", "MANAGER")
            .requestMatchers(HttpMethod.HEAD, "/api/v1/admin/reports", "/api/v1/admin/reports/{reportId}")
                .hasAnyRole("ADMIN", "MANAGER")
            // 문의·신고 본인 배정에는 관리자·매니저 세션과 운영 CSRF 검증을 적용한다.
            .requestMatchers(HttpMethod.PUT, INQUIRY_ASSIGNEE_PATH, "/api/v1/admin/reports/{reportId}/assignee")
                .hasAnyRole("ADMIN", "MANAGER")
            // 문의 초안·메모와 신고 검토 저장은 운영 세션·CSRF 검증을 거치고 담당자를 확인한다.
            .requestMatchers(HttpMethod.PATCH, "/api/v1/admin/inquiries/{inquiryId}/answer-draft",
                "/api/v1/admin/inquiries/{inquiryId}/internal-memo", "/api/v1/admin/reports/{reportId}/review")
                .hasAnyRole("ADMIN", "MANAGER")
            // 문의 답변과 신고 결과 확정에는 운영 세션과 CSRF 검증을 적용하고 현재 담당자를 확인한다.
            .requestMatchers(HttpMethod.POST, "/api/v1/admin/inquiries/{inquiryId}/answer/confirm",
                "/api/v1/admin/reports/{reportId}/resolve")
                .hasAnyRole("ADMIN", "MANAGER")
            // 보관 제안은 운영 세션과 CSRF를 검증한 매니저에게 허용하고 서비스에서 담당자를 확인한다.
            .requestMatchers(HttpMethod.POST, "/api/v1/admin/inquiries/{inquiryId}/retention-proposals",
                INQUIRY_ATTACHMENT_PATH + "/retention-proposals", "/api/v1/admin/reports/{reportId}/retention-proposals")
                .hasRole("MANAGER")
            // 보관 제안 조회와 결정은 관리자만 허용하고, 결정 요청에는 CSRF를 적용한다.
            .requestMatchers(HttpMethod.GET, RETENTION_PROPOSALS_PATH).hasRole("ADMIN")
            .requestMatchers(HttpMethod.HEAD, RETENTION_PROPOSALS_PATH).hasRole("ADMIN")
            .requestMatchers(HttpMethod.POST, RETENTION_PROPOSALS_PATH + "/{retentionId}/decision")
                .hasRole("ADMIN")
            // 제재 적용은 운영 세션과 CSRF를 검증하고 서비스에서 역할과 신고 범위를 확인한다.
            .requestMatchers(HttpMethod.POST, "/api/v1/admin/guests/{guestId}/sanctions")
                .hasAnyRole("ADMIN", "MANAGER")
            // 제재 해제에는 운영 세션 CSRF 검증과 관리자 권한을 적용한다.
            .requestMatchers(HttpMethod.POST, "/api/v1/admin/guests/{guestId}/sanctions/{sanctionId}/release")
                .hasRole("ADMIN")
            // 게스트 자료 삭제는 운영 세션 CSRF 검증을 통과한 관리자에게만 허용한다.
            .requestMatchers(HttpMethod.DELETE, "/api/v1/admin/guests/{guestId}").hasRole("ADMIN")
            // 문의 재배정과 게스트 변경 요청에는 운영 CSRF 검증과 관리자 역할을 적용한다.
            .requestMatchers(HttpMethod.PATCH, INQUIRY_ASSIGNEE_PATH, "/api/v1/admin/guests/{guestId}/role",
                "/api/v1/admin/guests/{guestId}/retention",
                "/api/v1/admin/guests/{guestId}/nickname").hasRole("ADMIN")
            // 원본 IP 열람 POST에도 관리자 역할과 운영 세션 CSRF 검증을 적용한다.
            .requestMatchers(HttpMethod.POST, "/api/v1/admin/guests/{guestId}/manager-invitations",
                "/api/v1/admin/guests/{guestId}/nickname/reset",
                "/api/v1/admin/guests/{guestId}/last-access-ip/reveal").hasRole("ADMIN")
            // 단일 IP 차단과 해제에도 운영 세션 CSRF 검증과 관리자 권한을 적용한다.
            .requestMatchers(HttpMethod.POST, "/api/v1/admin/ip-blocks",
                "/api/v1/admin/ip-blocks/{blockId}/release").hasRole("ADMIN")
            // 이용자 정보·IP 차단 및 제재 이력·운영 통계 조회는 관리자 세션에 허용한다.
            .requestMatchers(HttpMethod.GET, "/api/v1/admin/guests", "/api/v1/admin/guests/{guestId}",
                "/api/v1/admin/ip-blocks/history", "/api/v1/admin/sanctions/history",
                "/api/v1/admin/statistics/realtime", "/api/v1/admin/statistics/focus",
                "/api/v1/admin/statistics/period").hasRole("ADMIN")
            .requestMatchers(HttpMethod.HEAD, "/api/v1/admin/guests", "/api/v1/admin/guests/{guestId}",
                "/api/v1/admin/ip-blocks/history", "/api/v1/admin/sanctions/history",
                "/api/v1/admin/statistics/realtime", "/api/v1/admin/statistics/focus",
                "/api/v1/admin/statistics/period").hasRole("ADMIN")
            .anyRequest().denyAll())
        .exceptionHandling(handling -> handling
            .authenticationEntryPoint(unauthorized)
            .accessDeniedHandler((request, response, exception) ->
                writeError(response, ErrorCode.FORBIDDEN, objectMapper)))
        .build();
  }

  @Bean
  AuthenticationManager operatorAuthenticationManager(OperatorAccountRepository operatorAccounts,
      PasswordEncoder passwordEncoder) {
    // 운영자 테이블에서 로그인 ID를 찾고 기존 PasswordEncoder로 해시를 검증한다.
    var provider = new DaoAuthenticationProvider(loginId -> operatorAccounts.findByLoginId(loginId)
        .filter(OperatorAccount::isEnabled)
        .map(OperatorPrincipal::new)
        .orElseThrow(() -> new UsernameNotFoundException("운영자 인증 정보가 일치하지 않습니다.")));
    provider.setPasswordEncoder(passwordEncoder);
    return new ProviderManager(provider);
  }

  @Bean
  HttpSessionSecurityContextRepository operatorSecurityContextRepository() {
    return new HttpSessionSecurityContextRepository();
  }

  @Bean
  HttpSessionCsrfTokenRepository operatorCsrfTokenRepository() {
    return new HttpSessionCsrfTokenRepository();
  }

  @Bean
  SessionAuthenticationStrategy operatorSessionAuthenticationStrategy(
      HttpSessionCsrfTokenRepository operatorCsrfTokenRepository, OperatorSessionRegistry operatorSessions) {
    // 로그인 성공 후 세션 ID를 교체하고 CSRF 토큰을 폐기한 뒤 새 세션을 기록한다.
    return new CompositeSessionAuthenticationStrategy(List.of(
        new ChangeSessionIdAuthenticationStrategy(),
        new CsrfAuthenticationStrategy(operatorCsrfTokenRepository),
        new RegisterSessionAuthenticationStrategy(operatorSessions)));
  }

  @Bean
  HttpSessionEventPublisher operatorSessionEventPublisher() {
    // 로그아웃과 유휴 만료가 발생하면 서블릿의 세션 종료를 등록부에 전달한다.
    return new HttpSessionEventPublisher();
  }

  private void completeLogout(HttpServletRequest request, HttpServletResponse response,
      SameSite sameSite) {
    // 세션을 폐기한 뒤 발급 때와 같은 이름·경로·도메인으로 쿠키를 만료시킨다.
    SessionCookieConfig sessionCookie = request.getServletContext().getSessionCookieConfig();
    ResponseCookie expiredCookie = ResponseCookie.from(sessionCookie.getName(), "")
        .path(sessionCookie.getPath())
        .domain(sessionCookie.getDomain())
        .httpOnly(sessionCookie.isHttpOnly())
        .secure(sessionCookie.isSecure() || request.isSecure())
        .sameSite(sameSite == null ? null : sameSite.attributeValue())
        .maxAge(0)
        .build();
    // 만료 응답에 Max-Age=0이 명시되도록 헤더로 내보낸다.
    response.addHeader(HttpHeaders.SET_COOKIE, expiredCookie.toString());

    // 브라우저 이동 없이 상태 코드로 로그아웃 완료를 알린다.
    response.setStatus(HttpServletResponse.SC_NO_CONTENT);
  }

  private void writeError(HttpServletResponse response, ErrorCode errorCode, ObjectMapper objectMapper)
      throws IOException {
    response.setStatus(errorCode.getHttpStatus().value());
    response.setContentType("application/json;charset=UTF-8");
    objectMapper.writeValue(response.getOutputStream(), ApiResponse.error(errorCode));
  }
}
