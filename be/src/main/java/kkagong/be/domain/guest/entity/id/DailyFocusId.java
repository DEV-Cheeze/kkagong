package kkagong.be.domain.guest.entity.id;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@EqualsAndHashCode
public class DailyFocusId implements Serializable {

  @Column(name = "guest_id", nullable = false)
  private Long guestId;

  @Column(name = "focus_date", nullable = false)
  private LocalDate focusDate;
}
