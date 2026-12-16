package kkagong.be.domain.sanction.enums;

public enum GuestAccessScope {
  FULL_ACCESS(0),
  PRIVATE_STUDY(1),
  RESTRICTED(2);

  private final int restrictionLevel;

  GuestAccessScope(int restrictionLevel) {
    this.restrictionLevel = restrictionLevel;
  }

  public boolean allowsMoreThan(GuestAccessScope previous) {
    return restrictionLevel < previous.restrictionLevel;
  }

  public static GuestAccessScope forSanction(GuestSanctionType type) {
    return switch (type) {
      case FULL_SERVICE_RESTRICTION -> RESTRICTED;
      case SHARED_ROOM_RESTRICTION -> PRIVATE_STUDY;
      case WARNING, ROOM_KICK -> FULL_ACCESS;
    };
  }
}
