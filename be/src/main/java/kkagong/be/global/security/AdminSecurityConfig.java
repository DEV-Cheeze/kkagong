package kkagong.be.global.security;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import kkagong.be.domain.admin.repository.OperatorAccountRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.response.ApiResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
public class AdminSecurityConfig {

  @Bean
  @Order(1)
  SecurityFilterChain adminFilterChain(HttpSecurity http, ObjectMapper objectMapper,
      HttpSessionSecurityContextRepository operatorSecurityContextRepository,
      HttpSessionCsrfTokenRepository operatorCsrfTokenRepository) throws Exception {
    // 운영 API에는 게스트 체인보다 먼저 운영 세션과 CSRF 검증을 적용한다.
    return http
        .securityMatcher("/api/v1/admin/**")
        .cors(Customizer.withDefaults())
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
        .securityContext(context -> context.securityContextRepository(operatorSecurityContextRepository))
        .csrf(csrf -> csrf.csrfTokenRepository(operatorCsrfTokenRepository))
        .requestCache(AbstractHttpConfigurer::disable)
        .authorizeHttpRequests(auth -> auth
            // CSRF 조회와 로그인은 인증 전에 접근할 수 있으며, 로그인 POST도 CSRF 검증을 거친다.
            .requestMatchers(HttpMethod.GET, "/api/v1/admin/auth/csrf").permitAll()
            .requestMatchers(HttpMethod.POST, "/api/v1/admin/auth/login").permitAll()
            .anyRequest().denyAll())
        .exceptionHandling(handling -> handling
            .authenticationEntryPoint((request, response, exception) ->
                writeError(response, ErrorCode.UNAUTHORIZED, objectMapper))
            .accessDeniedHandler((request, response, exception) ->
                writeError(response, ErrorCode.FORBIDDEN, objectMapper)))
        .build();
  }

  @Bean
  AuthenticationManager operatorAuthenticationManager(OperatorAccountRepository operatorAccounts,
      PasswordEncoder passwordEncoder) {
    // 운영자 테이블에서 로그인 ID를 찾고 기존 PasswordEncoder로 해시를 검증한다.
    var provider = new DaoAuthenticationProvider(loginId -> operatorAccounts.findByLoginId(loginId)
        .map(account -> User.withUsername(account.getLoginId())
            .password(account.getPasswordHash())
            .roles(account.getRole().name())
            .build())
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
      HttpSessionCsrfTokenRepository operatorCsrfTokenRepository) {
    // 컨트롤러에서 인증하므로 세션 ID 교체와 CSRF 갱신 전략을 로그인 성공 시 호출한다.
    return new CompositeSessionAuthenticationStrategy(List.of(
        new ChangeSessionIdAuthenticationStrategy(),
        new CsrfAuthenticationStrategy(operatorCsrfTokenRepository)));
  }

  private void writeError(HttpServletResponse response, ErrorCode errorCode, ObjectMapper objectMapper)
      throws IOException {
    response.setStatus(errorCode.getHttpStatus().value());
    response.setContentType("application/json;charset=UTF-8");
    objectMapper.writeValue(response.getOutputStream(), ApiResponse.error(errorCode));
  }
}
