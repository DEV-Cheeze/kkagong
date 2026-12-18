package kkagong.be.domain.guest.dto.request;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

final class ToggleDeserializer extends ValueDeserializer<Boolean> {

  @Override
  public Boolean deserialize(JsonParser parser, DeserializationContext context) {
    return switch (parser.currentToken()) {
      case VALUE_TRUE -> true;
      case VALUE_FALSE -> false;
      default -> context.reportInputMismatch(Boolean.class, "켜짐 여부는 불리언이어야 합니다.");
    };
  }
}
