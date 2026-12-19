package kkagong.be.domain.guest.enums;

public enum DrinkType {
  Americano_ICE("아이스 아메리카노"),
  Americano_HOT("핫 아메리카노"),
  CafeLatte_ICE("아이스 카페라떼"),
  CafeLatte_HOT("핫 카페라떼"),
  Lemonade_ICE("아이스 레모네이드"),
  MatchaLatte_HOT("핫 말차라떼"),
  MatchaLatte_ICE("아이스 말차라떼"),
  ChocolateLatte_HOT("핫 초코라떼"),
  ChocolateLatte_ICE("아이스 초코라떼")
  ;

  private final String displayName;

  DrinkType(String displayName) {
    this.displayName = displayName;
  }

  public String displayName() {
    return displayName;
  }
}
