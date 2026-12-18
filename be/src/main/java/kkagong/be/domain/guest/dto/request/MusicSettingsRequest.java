package kkagong.be.domain.guest.dto.request;

import org.hibernate.validator.constraints.Range;
import tools.jackson.databind.annotation.JsonDeserialize;

public record MusicSettingsRequest(
    @Range(min = 0, max = 100, message = "음량은 0부터 100까지 입력할 수 있습니다.")
    @JsonDeserialize(using = VolumeDeserializer.class)
    Integer volume,
    @JsonDeserialize(using = ToggleDeserializer.class)
    Boolean shuffleEnabled,
    @JsonDeserialize(using = ToggleDeserializer.class)
    Boolean spatialAudioEnabled
) {
}
