package kkagong.be.domain.admin.dto.response;

import java.time.LocalDateTime;
import java.util.List;
import kkagong.be.domain.admin.enums.GuestRole;

public record AdminGuestListResponse(
    List<GuestItem> guests,
    int page,
    int size,
    long totalElements,
    int totalPages
) {

  public record GuestItem(
      Long guestId,
      String nickname,
      GuestRole role,
      LocalDateTime createdAt,
      LocalDateTime lastSeenAt,
      LocalDateTime expiresAt
  ) {
  }
}
