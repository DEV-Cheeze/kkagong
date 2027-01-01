package kkagong.be.domain.notification.dto.response;

import java.time.Instant;
import java.util.List;
import kkagong.be.domain.notification.enums.GuestNotificationType;
import kkagong.be.domain.report.enums.ReportResultType;
import kkagong.be.domain.sanction.enums.GuestAccessScope;
import kkagong.be.domain.sanction.enums.GuestSanctionType;

public record GuestNotificationListResponse(List<NotificationItem> notifications, int page, int size, boolean hasNext) {

  public record NotificationItem(
      long notificationId, GuestNotificationType type, String message, Instant createdAt, Instant readAt, Source source
  ) {
  }

  public sealed interface Source permits InquirySource, ReportSource, SanctionSource, NoticeSource {
  }

  public record NoticeSource(long noticeId) implements Source {
  }

  public record InquirySource(long inquiryId) implements Source {
  }

  public record ReportSource(long reportId, ReportResultType resultType, String publicResult) implements Source {
  }

  public record SanctionSource(
      long sanctionId, GuestSanctionType sanctionType, Instant restrictionExpiresAt, GuestAccessScope accessScopeAfterRelease
  ) implements Source {
  }
}
