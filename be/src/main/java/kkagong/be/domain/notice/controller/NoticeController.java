package kkagong.be.domain.notice.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.UUID;
import kkagong.be.domain.notice.dto.response.NoticeDetailResponse;
import kkagong.be.domain.notice.dto.response.NoticeLikeResponse;
import kkagong.be.domain.notice.dto.response.NoticeListResponse;
import kkagong.be.domain.notice.dto.response.NoticeReadResponse;
import kkagong.be.domain.notice.service.NoticeLikeService;
import kkagong.be.domain.notice.service.NoticeQueryService;
import kkagong.be.domain.notice.service.NoticeReadService;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/notices")
public class NoticeController {

  private static final String VIEWER_COOKIE = "noticeViewer";

  private final NoticeQueryService notices;
  private final NoticeLikeService likes;
  private final NoticeReadService reads;

  @GetMapping
  public ResponseEntity<ApiResponse<NoticeListResponse>> getNotices(@AuthenticationPrincipal Long guestId,
      @RequestParam(name = "page", defaultValue = "0") int page,
      @RequestParam(name = "size", defaultValue = "20") int size) {
    // 로그인 여부와 게스트에 따라 본인 좋아요 상태가 달라지므로 응답 캐시를 막는다.
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(notices.getNotices(guestId, page, size)));
  }

  @GetMapping("/{noticeId}")
  public ResponseEntity<ApiResponse<NoticeDetailResponse>> getNotice(@PathVariable("noticeId") long noticeId,
      @AuthenticationPrincipal Long guestId, @CookieValue(name = VIEWER_COOKIE, required = false) String viewer,
      HttpServletRequest request, HttpServletResponse response) {
    var notice = notices.getNotice(noticeId, guestId);
    // 상세 GET에서만 비로그인 식별자를 준비하고 조회수는 별도의 읽음 요청에서 반영한다.
    if (guestId == null && "GET".equals(request.getMethod()) && browserId(viewer) == null) {
      var cookie = ResponseCookie.from(VIEWER_COOKIE, UUID.randomUUID().toString())
          .path("/api/v1/notices").httpOnly(true).secure(request.isSecure()).sameSite("Lax")
          .maxAge(Duration.ofDays(365)).build();
      response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(notice));
  }

  @PutMapping("/{noticeId}/read")
  public ResponseEntity<ApiResponse<NoticeReadResponse>> markRead(@PathVariable("noticeId") long noticeId,
      @AuthenticationPrincipal Long guestId, @CookieValue(name = VIEWER_COOKIE, required = false) String viewer) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(ApiResponse.ok(reads.markRead(noticeId, guestId, browserId(viewer))));
  }

  private UUID browserId(String viewer) {
    if (viewer == null || viewer.length() != 36) {
      return null;
    }
    try {
      UUID id = UUID.fromString(viewer);
      return id.toString().equals(viewer) && id.version() == 4 && id.variant() == 2 ? id : null;
    } catch (IllegalArgumentException exception) {
      return null;
    }
  }

  @PutMapping("/{noticeId}/like")
  public ResponseEntity<ApiResponse<NoticeLikeResponse>> likeNotice(@PathVariable("noticeId") long noticeId,
      @AuthenticationPrincipal Long guestId) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(ApiResponse.ok(likes.setLike(noticeId, guestId, true)));
  }

  @DeleteMapping("/{noticeId}/like")
  public ResponseEntity<ApiResponse<NoticeLikeResponse>> unlikeNotice(@PathVariable("noticeId") long noticeId,
      @AuthenticationPrincipal Long guestId) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(ApiResponse.ok(likes.setLike(noticeId, guestId, false)));
  }
}
