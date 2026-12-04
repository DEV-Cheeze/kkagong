package kkagong.be.domain.todo.entity;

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
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import kkagong.be.domain.guest.entity.Guest;
import kkagong.be.domain.guest.enums.CharacterType;
import kkagong.be.domain.guest.enums.DrinkType;
import kkagong.be.global.entity.BaseEntity;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "todo", uniqueConstraints = @UniqueConstraint(columnNames = {"guest_id", "create_request_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Todo extends BaseEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long todoId;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "guest_id", nullable = false)
  private Guest guest;

  @Column(name = "create_request_id", nullable = false, updatable = false)
  private UUID createRequestId;

  @Column(name = "title", nullable = false, columnDefinition = "text")
  private String title;

  @Column(name = "planned_date", nullable = false)
  private LocalDate plannedDate;

  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  @Column(name = "reference_start_time")
  private LocalTime referenceStartTime;

  @Column(name = "reference_end_time")
  private LocalTime referenceEndTime;

  @Column(name = "completed_at")
  private Instant completedAt;

  @Version
  @Column(name = "version", nullable = false)
  private Integer version;

  @Builder
  public Todo(Guest guest, UUID createRequestId, String title, LocalDate plannedDate, int sortOrder,
      LocalTime referenceStartTime, LocalTime referenceEndTime) {
    this.guest = guest;
    this.createRequestId = createRequestId;
    this.title = title;
    this.plannedDate = plannedDate;
    this.sortOrder = sortOrder;
    this.referenceStartTime = referenceStartTime;
    this.referenceEndTime = referenceEndTime;
  }

  public void updateTodo(String title, LocalTime referenceStartTime, LocalTime referenceEndTime){
    this.title = title != null ? title : this.title;
    this.referenceStartTime = referenceStartTime;
    this.referenceEndTime = referenceStartTime == null ? null : referenceEndTime;
  }

  // 기존 항목을 대상 날짜의 순번으로 옮긴다.
  public void movePlannedDate(LocalDate plannedDate, int sortOrder) {
    this.plannedDate = plannedDate;
    this.sortOrder = sortOrder;
  }

  public void complete(Instant completedAt) {
    if (this.completedAt == null) {
      this.completedAt = completedAt;
    }
  }

  public void cancelCompletion() {
    this.completedAt = null;
  }
}
