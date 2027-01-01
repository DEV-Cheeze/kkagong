package kkagong.be.domain.notice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "notice_read")
public class NoticeRead {

  @Id
  private Long id;

  @Column(name = "notice_id", nullable = false)
  private long noticeId;

  @Column(name = "guest_id")
  private Long guestId;

  protected NoticeRead() {
  }
}
