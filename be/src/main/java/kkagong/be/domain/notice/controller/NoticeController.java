package kkagong.be.domain.notice.controller;

import kkagong.be.domain.notice.dto.response.NoticeDetailResponse;
import kkagong.be.domain.notice.dto.response.NoticeLikeResponse;
import kkagong.be.domain.notice.dto.response.NoticeListResponse;
import kkagong.be.domain.notice.service.NoticeLikeService;
import kkagong.be.domain.notice.service.NoticeQueryService;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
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

  private final NoticeQueryService notices;
  private final NoticeLikeService likes;

  @GetMapping
  public ResponseEntity<ApiResponse<NoticeListResponse>> getNotices(@AuthenticationPrincipal Long guestId,
      @RequestParam(name = "page", defaultValue = "0") int page,
      @RequestParam(name = "size", defaultValue = "20") int size) {
    // 로그인 여부와 게스트에 따라 본인 좋아요 상태가 달라지므로 응답 캐시를 막는다.
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(notices.getNotices(guestId, page, size)));
  }

  @GetMapping("/{noticeId}")
  public ResponseEntity<ApiResponse<NoticeDetailResponse>> getNotice(@PathVariable("noticeId") long noticeId,
      @AuthenticationPrincipal Long guestId) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(notices.getNotice(noticeId, guestId)));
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
