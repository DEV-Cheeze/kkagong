package kkagong.be.domain.admin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "daily_focus_statistics")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DailyFocusStatistic {

  @Id
  @Column(name = "stat_date")
  private LocalDate statDate;

  @Column(name = "qualified_guest_count", nullable = false)
  private long qualifiedGuestCount;

  @Column(name = "total_focus_ms", nullable = false)
  private long totalFocusMs;

  @Column(name = "as_of", nullable = false)
  private Instant asOf;

  @Column(name = "finalized_at", nullable = false)
  private Instant finalizedAt;
}
