package kkagong.be.domain.guest.dto.request;

import tools.jackson.databind.annotation.JsonDeserialize;

public record AudioSettingsRequest(
    @JsonDeserialize(using = ToggleDeserializer.class)
    Boolean endSoundEnabled,
    @JsonDeserialize(using = ToggleDeserializer.class)
    Boolean masterMuted
) {
}
