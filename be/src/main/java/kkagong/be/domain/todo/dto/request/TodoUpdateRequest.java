package kkagong.be.domain.todo.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;
import lombok.Getter;

@Getter
public class TodoUpdateRequest {

  @Size(min = 1, max = 60, message = "할 일 제목은 1자 이상 60자 이하여야 합니다.")
  private String title;
  private LocalTime referenceStartTime;
  private LocalTime referenceEndTime;

  @JsonIgnore
  private boolean referenceStartTimePresent;

  @JsonIgnore
  private boolean referenceEndTimePresent;

  public void setTitle(String title) {
    // 앞뒤 공백을 제거한 제목을 검증하고 저장한다.
    this.title = title == null ? null : title.strip();
  }

  // 요청에 시간 필드가 있으면 명시적인 null도 변경으로 기록한다.
  @JsonSetter(value = "referenceStartTime", nulls = Nulls.SET)
  public void setReferenceStartTime(LocalTime referenceStartTime) {
    this.referenceStartTime = referenceStartTime;
    this.referenceStartTimePresent = true;
  }

  @JsonSetter(value = "referenceEndTime", nulls = Nulls.SET)
  public void setReferenceEndTime(LocalTime referenceEndTime) {
    this.referenceEndTime = referenceEndTime;
    this.referenceEndTimePresent = true;
  }
}
