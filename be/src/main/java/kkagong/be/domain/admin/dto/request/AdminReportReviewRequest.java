package kkagong.be.domain.admin.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import lombok.Getter;

@Getter
public class AdminReportReviewRequest {

  private String internalReview;
  private String publicResult;

  @JsonIgnore
  private boolean internalReviewPresent;
  @JsonIgnore
  private boolean publicResultPresent;

  // 요청에 포함된 필드는 null까지 변경으로 기록해 생략한 필드와 구분한다.
  @JsonSetter(value = "internalReview", nulls = Nulls.SET)
  public void setInternalReview(String internalReview) {
    this.internalReview = internalReview;
    this.internalReviewPresent = true;
  }

  @JsonSetter(value = "publicResult", nulls = Nulls.SET)
  public void setPublicResult(String publicResult) {
    this.publicResult = publicResult;
    this.publicResultPresent = true;
  }
}
