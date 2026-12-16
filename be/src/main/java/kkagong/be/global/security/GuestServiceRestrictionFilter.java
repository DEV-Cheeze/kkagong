package kkagong.be.global.security;

import static kkagong.be.global.security.GuestIpBlockFilter.GUEST_API;
import static kkagong.be.global.security.GuestIpBlockFilter.INQUIRY_READ;
import static kkagong.be.global.security.GuestIpBlockFilter.INQUIRY_SUBMISSION;
import static kkagong.be.global.security.GuestIpBlockFilter.SELF_DELETION;
import static kkagong.be.global.security.GuestIpBlockFilter.STOMP_HANDSHAKE;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import kkagong.be.domain.sanction.service.GuestRestrictionService;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

@RequiredArgsConstructor
public class GuestServiceRestrictionFilter extends OncePerRequestFilter {

  private final GuestRestrictionService restrictions;
  private final ObjectMapper objectMapper;

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    // 문의 접수·본인 목록과 답변 조회·본인 삭제는 기존 게스트 인증을 거쳐 처리한다.
    return !(GUEST_API.matches(request) || STOMP_HANDSHAKE.matches(request))
        || INQUIRY_SUBMISSION.matches(request) || INQUIRY_READ.matches(request)
        || SELF_DELETION.matches(request);
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null && authentication.isAuthenticated()
        && authentication.getPrincipal() instanceof Long guestId) {
      // 인증된 게스트의 유효한 제한만 확인한다. 미인증 요청의 응답은 기존 인증 규칙에서 처리한다.
      var restriction = restrictions.findFullServiceRestriction(guestId);
      if (restriction.isPresent()) {
        writeRestrictionNotice(response, restriction.get().getExpiresAt());
        return;
      }
    }
    chain.doFilter(request, response);
  }

  private void writeRestrictionNotice(HttpServletResponse response, Instant expiresAt) throws IOException {
    // 제재 안내는 공개 문구와 만료 시각으로 제공한다. 운영자가 작성한 사유는 감사 이력에 보관한다.
    ErrorCode code = ErrorCode.FULL_SERVICE_RESTRICTED;
    int status = code.getHttpStatus().value();
    response.setStatus(status);
    response.setContentType("application/json;charset=UTF-8");
    response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    var notice = new RestrictionNotice(code.name(), expiresAt);
    objectMapper.writeValue(response.getOutputStream(), new ApiResponse<>(status, code.getMessage(), notice));
  }

  private record RestrictionNotice(String reasonCode, Instant expiresAt) {
  }
}
