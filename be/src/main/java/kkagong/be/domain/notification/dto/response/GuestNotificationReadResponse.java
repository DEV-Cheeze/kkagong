package kkagong.be.domain.notification.dto.response;

import java.time.Instant;

public record GuestNotificationReadResponse(long notificationId, Instant readAt) {
}
