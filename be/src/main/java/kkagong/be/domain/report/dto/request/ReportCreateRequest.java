package kkagong.be.domain.report.dto.request;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import kkagong.be.domain.report.enums.ReportType;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

public record ReportCreateRequest(
    @NotNull(message = "신고 대상의 참여 ID를 입력해 주세요.") UUID targetParticipationId,
    @NotNull(message = "신고 유형을 선택해 주세요.")
    @JsonDeserialize(using = ReportCreateRequest.TypeDeserializer.class) ReportType type,
    @JsonDeserialize(using = ReportCreateRequest.DescriptionDeserializer.class) String description
) {

  static final class TypeDeserializer extends ValueDeserializer<ReportType> {

    @Override
    public ReportType deserialize(JsonParser parser, DeserializationContext context) {
      // 확정된 유형 이름을 JSON 문자열 한 개로 받는다.
      if (!parser.hasToken(JsonToken.VALUE_STRING)) {
        return context.reportInputMismatch(ReportType.class, "신고 유형은 문자열 한 개로 입력해 주세요.");
      }
      try {
        return ReportType.valueOf(parser.getString());
      } catch (IllegalArgumentException exception) {
        return context.reportInputMismatch(ReportType.class, "지원하지 않는 신고 유형입니다.");
      }
    }
  }

  static final class DescriptionDeserializer extends ValueDeserializer<String> {

    @Override
    public String deserialize(JsonParser parser, DeserializationContext context) {
      // 설명을 문자열로 받아야 OTHER의 필수 설명을 일반 텍스트로 확인할 수 있다.
      if (!parser.hasToken(JsonToken.VALUE_STRING)) {
        return context.reportInputMismatch(String.class, "신고 설명은 문자열로 입력해 주세요.");
      }
      return parser.getString();
    }
  }
}
