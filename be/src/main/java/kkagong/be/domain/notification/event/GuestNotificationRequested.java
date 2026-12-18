package kkagong.be.domain.notification.event;

import java.time.Instant;
import kkagong.be.domain.notification.enums.GuestNotificationType;

public record GuestNotificationRequested(long guestId, GuestNotificationType type, long sourceId, Instant createdAt) {
}
