package kkagong.be.domain.guest.event;

import java.time.LocalDate;

public sealed interface GuestAccessRecorded {

  record Issuance() implements GuestAccessRecorded {
  }

  record Revisit(LocalDate statDate) implements GuestAccessRecorded {
  }
}
