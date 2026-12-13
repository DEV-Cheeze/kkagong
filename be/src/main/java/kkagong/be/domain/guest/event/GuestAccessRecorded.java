package kkagong.be.domain.guest.event;

import java.time.LocalDate;

public record GuestAccessRecorded(LocalDate statDate, Type type) {

  public enum Type {
    ISSUANCE,
    REVISIT
  }
}
