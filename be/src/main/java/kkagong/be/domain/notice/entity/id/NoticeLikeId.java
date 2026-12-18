package kkagong.be.domain.notice.entity.id;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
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
public class NoticeLikeId implements Serializable {

  @Column(name = "notice_id", nullable = false)
  private Long noticeId;

  @Column(name = "guest_id", nullable = false)
  private Long guestId;
}
