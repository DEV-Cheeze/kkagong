package kkagong.be.global.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import kkagong.be.domain.admin.repository.IpBlockRepository;
import kkagong.be.domain.admin.repository.IpBlockRepository.StompBlockStatus;
import kkagong.be.domain.guest.dto.response.GuestIpBlockResponse;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

@RequiredArgsConstructor
public class GuestIpBlockFilter extends OncePerRequestFilter {

  public static final String CLIENT_IP_ATTRIBUTE = GuestIpBlockFilter.class.getName() + ".clientIp";

  private static final RequestMatcher GUEST_API = PathPatternRequestMatcher.withDefaults()
      .matcher("/api/v1/**");
  private static final RequestMatcher STOMP_HANDSHAKE = PathPatternRequestMatcher.withDefaults()
      .matcher("/ws-stomp");
  private static final RequestMatcher SELF_DELETION = PathPatternRequestMatcher.withDefaults()
      .matcher(HttpMethod.DELETE, "/api/v1/guests/me");
  private static final RequestMatcher INQUIRY_SUBMISSION = PathPatternRequestMatcher.withDefaults()
      .matcher(HttpMethod.POST, "/api/v1/inquiries");
  // 문의 목록과 상세의 조회 경로만 예외로 두어 첨부 경로에는 일반 차단을 적용한다.
  static final RequestMatcher INQUIRY_READ = new OrRequestMatcher(
      PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/v1/inquiries"),
      PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.HEAD, "/api/v1/inquiries"),
      PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/v1/inquiries/{inquiryId}"),
      PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.HEAD, "/api/v1/inquiries/{inquiryId}"));

  private final ClientIpResolver clientIpResolver;
  private final Optional<IpBlockRepository> ipBlocks;
  private final Clock clock;
  private final ObjectMapper objectMapper;

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    // WebSocket 업그레이드 요청에서도 같은 IP를 판정해 세션에 전달한다.
    if (STOMP_HANDSHAKE.matches(request)) {
      return false;
    }
    // 본인 자료 삭제와 문의 접수·조회에는 뒤의 게스트 쿠키 인증을 적용한다.
    return ipBlocks.isEmpty() || !GUEST_API.matches(request)
        || SELF_DELETION.matches(request) || INQUIRY_SUBMISSION.matches(request) || INQUIRY_READ.matches(request);
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
      FilterChain filterChain) throws ServletException, IOException {
    // 요청에서 판정한 IP로 커밋된 활성 규칙을 조회한다.
    Instant expiresAt = clientIpResolver.resolve(request)
        .flatMap(ipAddress -> checkIpBlock(request, ipAddress))
        .orElse(null);
    if (expiresAt == null) {
      filterChain.doFilter(request, response);
      return;
    }

    // 가입·재방문이나 WebSocket 업그레이드 전에 공개 안내 사유와 차단 종료 시각을 돌려준다.
    ErrorCode errorCode = ErrorCode.IP_BLOCKED;
    int status = errorCode.getHttpStatus().value();
    response.setStatus(status);
    response.setContentType("application/json;charset=UTF-8");
    response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    var notice = new GuestIpBlockResponse(errorCode.name(), expiresAt);
    objectMapper.writeValue(response.getOutputStream(), new ApiResponse<>(status, errorCode.getMessage(), notice));
  }

  private Optional<Instant> checkIpBlock(HttpServletRequest request, String ipAddress) {
    if (!STOMP_HANDSHAKE.matches(request)) {
      return ipBlocks.flatMap(blocks -> blocks.findActiveExpiration(ipAddress, clock.instant()));
    }

    // 허용된 핸드셰이크가 확인한 최신 차단 ID를 IP와 함께 세션에 전달한다.
    var status = ipBlocks.map(blocks -> blocks.findStompBlockStatus(ipAddress, clock.instant()))
        .orElseGet(() -> new StompBlockStatus(0L, Optional.empty()));
    request.setAttribute(CLIENT_IP_ATTRIBUTE, new StompClientIp(ipAddress, status.latestBlockId()));
    return status.activeExpiration();
  }

  public record StompClientIp(String address, long latestBlockId) {
  }
}
