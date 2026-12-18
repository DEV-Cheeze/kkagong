package kkagong.be.domain.guest.dto.request;

public record DisplaySettingsRequest(
    Boolean shareCurrentTask,
    Boolean shareTodayTasks
) {
}
