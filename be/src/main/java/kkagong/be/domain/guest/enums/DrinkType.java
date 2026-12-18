package kkagong.be.domain.guest.enums;

public enum DrinkType {
  Americano_ICE("아이스 아메리카노"),
  CafeLatte_ICE("아이스 카페라떼");

  private final String displayName;

  DrinkType(String displayName) {
    this.displayName = displayName;
  }

  public String displayName() {
    return displayName;
  }
}
