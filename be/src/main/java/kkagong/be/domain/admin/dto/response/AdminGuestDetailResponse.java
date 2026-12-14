package kkagong.be.domain.admin.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import kkagong.be.domain.admin.enums.GuestRole;
import kkagong.be.domain.guest.dto.GuestProfile;
import kkagong.be.domain.guest.dto.MaskedGuestAccessIp;
import kkagong.be.domain.room.dto.response.RoomMembershipResponse;
import kkagong.be.domain.room.dto.response.RoomStateResponse.PublicTimer;

public record AdminGuestDetailResponse(
    Long guestId,
    GuestProfile profile,
    GuestRole role,
    LocalDateTime createdAt,
    LocalDateTime lastSeenAt,
    @JsonInclude(JsonInclude.Include.ALWAYS) MaskedGuestAccessIp lastAccessIp,
    LocalDateTime expiresAt,
    RoomMembershipResponse membership,
    PublicTimer timer,
    List<DailyFocusItem> dailyFocus
) {

  public record DailyFocusItem(
      LocalDate focusDate,
      long totalFocusMs,
      long savedFocusMs,
      long pendingFocusMs,
      FocusSaveStatus saveStatus
  ) {
  }

  public enum FocusSaveStatus {
    SAVED,
    PENDING,
    RETRY_PENDING
  }
}
