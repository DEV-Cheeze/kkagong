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
@Table(name = "daily_service_activity_peak")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DailyServiceActivityPeak {

  @Id
  @Column(name = "stat_date")
  private LocalDate statDate;

  @Column(name = "peak_open_room_count", nullable = false)
  private int peakOpenRoomCount;

  @Column(name = "peak_open_room_at", nullable = false)
  private Instant peakOpenRoomAt;

  @Column(name = "peak_connected_guest_count", nullable = false)
  private long peakConnectedGuestCount;

  @Column(name = "peak_connected_guest_at", nullable = false)
  private Instant peakConnectedGuestAt;
}
