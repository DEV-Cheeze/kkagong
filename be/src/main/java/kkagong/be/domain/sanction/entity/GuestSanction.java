package kkagong.be.domain.sanction.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.report.entity.Report;
import kkagong.be.domain.sanction.enums.GuestAccessScope;
import kkagong.be.domain.sanction.enums.GuestSanctionType;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "guest_sanction")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GuestSanction {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long sanctionId;

  // 자료 삭제 시 DB가 대상 참조를 해제하고 조치 이력을 보존한다.
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "guest_id", updatable = false)
  private Guest guest;

  // 신고 검토에서 시작한 조치는 관련 신고를 함께 저장한다.
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "report_id", updatable = false)
  private Report report;

  @Enumerated(EnumType.STRING)
  @Column(name = "type", nullable = false, updatable = false, length = 32)
  private GuestSanctionType type;

  @Column(name = "target_participation_id", updatable = false)
  private UUID targetParticipationId;

  @Column(name = "applied_at", nullable = false, updatable = false)
  private Instant appliedAt;

  @Column(name = "expires_at", updatable = false)
  private Instant expiresAt;

  @Column(name = "released_at")
  private Instant releasedAt;

  @Column(name = "release_observed_at")
  private Instant releaseObservedAt;

  // 만료는 시각으로 판단한다. 이 값은 만료 알림을 이미 판정했는지만 표시한다.
  @Column(name = "expiration_checked", nullable = false)
  private boolean expirationChecked;

  @Enumerated(EnumType.STRING)
  @Column(name = "access_scope_after_release", length = 16)
  private GuestAccessScope accessScopeAfterRelease;

  @Builder
  public GuestSanction(Guest guest, Report report, GuestSanctionType type, UUID targetParticipationId,
      Instant appliedAt, Instant expiresAt) {
    this.guest = Objects.requireNonNull(guest);
    this.type = Objects.requireNonNull(type);
    this.appliedAt = Objects.requireNonNull(appliedAt);

    // 강제 퇴장은 현재 좌석 배정의 참여 ID를 기록해 해당 참여를 식별한다.
    if ((type == GuestSanctionType.ROOM_KICK) != (targetParticipationId != null)) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 이용 제한은 만료 시각을 생략하면 무기한이며, 기간제는 적용 시각 뒤에 만료된다.
    if (expiresAt != null && (!type.isRestriction() || !expiresAt.isAfter(appliedAt))) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }
    this.report = report;
    this.targetParticipationId = targetParticipationId;
    this.expiresAt = expiresAt;
  }

  public boolean release(Instant releasedAt) {
    Objects.requireNonNull(releasedAt);

    // 아직 유효한 이용 제한의 최초 수동 해제 시각을 기록한다.
    if (!type.isRestriction() || this.releasedAt != null || releasedAt.isBefore(appliedAt)
        || (expiresAt != null && !releasedAt.isBefore(expiresAt))) {
      return false;
    }
    this.releasedAt = releasedAt;
    return true;
  }

  public void markExpirationChecked() {
    expirationChecked = true;
  }

  public void observeManualRelease(Instant observedAt) {
    releaseObservedAt = observedAt;
  }

  public void recordAccessScopeAfterRelease(GuestAccessScope accessScope) {
    accessScopeAfterRelease = accessScope;
  }
}
