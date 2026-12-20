package kkagong.be.domain.guest.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "guest_identity", uniqueConstraints = {
    @UniqueConstraint(name = "uq_guest_identity_issuer_subject", columnNames = {"issuer", "subject"}),
    @UniqueConstraint(name = "uq_guest_identity_guest_provider", columnNames = {"guest_id", "provider"})
})
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GuestIdentity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "guest_id", nullable = false)
  @OnDelete(action = OnDeleteAction.CASCADE)
  private Guest guest;

  @Column(nullable = false)
  private String provider;

  @Column(nullable = false)
  private String issuer;

  @Column(nullable = false)
  private String subject;

  @Column(name = "linked_at", nullable = false)
  private Instant linkedAt;
}
