package kkagong.be.domain.admin.dto.request;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import lombok.Getter;

@Getter
public class AdminNoticeUpdateRequest {

  private String title;
  private String body;

  // 생략한 필드는 유지하고 명시적인 null은 잘못된 요청으로 처리한다.
  @JsonSetter(value = "title", nulls = Nulls.FAIL)
  public void setTitle(String title) {
    this.title = title;
  }

  @JsonSetter(value = "body", nulls = Nulls.FAIL)
  public void setBody(String body) {
    this.body = body;
  }
}
