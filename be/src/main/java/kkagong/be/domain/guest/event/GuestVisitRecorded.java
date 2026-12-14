package kkagong.be.domain.guest.event;

import java.time.Instant;

// 가입과 재방문에서 기록한 정상 접속 시각을 전달한다.
public record GuestVisitRecorded(Long guestId, Instant collectedAt) {
}
