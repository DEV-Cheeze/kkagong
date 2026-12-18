package kkagong.be.domain.notification.controller;

import kkagong.be.domain.notification.dto.response.GuestNotificationListResponse;
import kkagong.be.domain.notification.dto.response.GuestNotificationReadResponse;
import kkagong.be.domain.notification.dto.response.GuestNotificationUnreadCountResponse;
import kkagong.be.domain.notification.service.GuestNotificationQueryService;
import kkagong.be.domain.notification.service.GuestNotificationReadStatusService;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class GuestNotificationController {

  private final GuestNotificationQueryService notifications;
  private final GuestNotificationReadStatusService readStatus;

  @GetMapping
  public ResponseEntity<ApiResponse<GuestNotificationListResponse>> getNotifications(
      @AuthenticationPrincipal Long guestId,
      @RequestParam(name = "page", defaultValue = "0") int page,
      @RequestParam(name = "size", defaultValue = "20") int size) {
    // 본인 알림을 쿠키 인증으로 확인하고, 다른 세션에서 재사용되지 않도록 응답 캐시를 막는다.
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(ApiResponse.ok(notifications.getNotifications(guestId, page, size)));
  }

  @GetMapping("/unread-count")
  public ResponseEntity<ApiResponse<GuestNotificationUnreadCountResponse>> getUnreadCount(
      @AuthenticationPrincipal Long guestId) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(ApiResponse.ok(notifications.getUnreadCount(guestId)));
  }

  @PutMapping("/{notificationId}/read")
  public ResponseEntity<ApiResponse<GuestNotificationReadResponse>> markRead(
      @PathVariable("notificationId") long notificationId, @AuthenticationPrincipal Long guestId) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(ApiResponse.ok(readStatus.markRead(guestId, notificationId)));
  }
}
