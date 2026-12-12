package kkagong.be.domain.guest.dto.request;

import org.hibernate.validator.constraints.Range;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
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

  static final class ToggleDeserializer extends ValueDeserializer<Boolean> {

    @Override
    public Boolean deserialize(JsonParser parser, DeserializationContext context) {
      return switch (parser.currentToken()) {
        case VALUE_TRUE -> true;
        case VALUE_FALSE -> false;
        default -> context.reportInputMismatch(Boolean.class, "켜짐 여부는 불리언이어야 합니다.");
      };
    }
  }
}
