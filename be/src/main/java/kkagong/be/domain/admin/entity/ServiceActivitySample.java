package kkagong.be.domain.admin.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "service_activity_sample")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ServiceActivitySample {

  @Id
  @Column(name = "sampled_at")
  private Instant sampledAt;

  @Column(name = "open_room_count", nullable = false)
  private int openRoomCount;

  @Column(name = "connected_guest_count", nullable = false)
  private long connectedGuestCount;
}
