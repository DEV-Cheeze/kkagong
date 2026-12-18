package kkagong.be.domain.guest.enums;

import java.util.List;

public enum SoundCodes {

  KEYBOARD, CAFE, WRITING, OUTSIDE, RAIN, FIREPLACE;

  // OUTSIDE는 기존 DB 행의 매핑에 사용한다. 조회와 변경에는 제공 코드만 사용한다.
  private static final List<SoundCodes> AVAILABLE_CODES =
      List.of(KEYBOARD, CAFE, WRITING, RAIN, FIREPLACE);

  public static List<SoundCodes> availableCodes() {
    return AVAILABLE_CODES;
  }
}
