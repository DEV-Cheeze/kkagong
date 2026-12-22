package kkagong.be.domain.room.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kkagong.be.domain.guest.dto.GuestProfile;
import kkagong.be.domain.guest.dto.response.FocusHistoryResponse.DailyFocus;
import kkagong.be.domain.room.dto.response.RoomStateResponse.PublicTimer;

public record RoomParticipantProfileResponse(
    UUID participationId,
    GuestProfile profile,
    PublicTimer timer,
    Instant visitStartedAt,
    long visitFocusMs,
    boolean shareCurrentTask,
    @JsonInclude(JsonInclude.Include.NON_NULL) String currentTaskTitle,
    boolean shareTodayTasks,
    @JsonInclude(JsonInclude.Include.NON_NULL) TodayTasks todayTasks,
    List<DailyFocus> dailyFocus,
    boolean socialVerified
) {

  public record TodayTasks(LocalDate date, List<Task> incomplete, List<Task> completed,
                           int incompleteCount, int completedCount) {
  }

  public record Task(long todoId, String title) {
  }
}
