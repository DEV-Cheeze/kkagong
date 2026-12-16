package kkagong.be.domain.sanction.enums;

public enum GuestSanctionType {
  WARNING,
  ROOM_KICK,
  SHARED_ROOM_RESTRICTION,
  FULL_SERVICE_RESTRICTION;

  // 지속 기간과 수동 해제를 사용하는 조치 유형이다.
  public boolean isRestriction() {
    return this == SHARED_ROOM_RESTRICTION || this == FULL_SERVICE_RESTRICTION;
  }
}
