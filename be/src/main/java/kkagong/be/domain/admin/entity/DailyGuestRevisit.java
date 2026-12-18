package kkagong.be.domain.admin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "daily_guest_revisit")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DailyGuestRevisit {

  @Id
  @Column(name = "stat_date")
  private LocalDate statDate;

  @Column(name = "revisit_count", nullable = false)
  private long revisitCount;
}
