package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.Instant;
import kkagong.be.domain.admin.dto.response.AdminRealtimeStatisticsResponse;
import kkagong.be.global.metrics.RecentGuestActivity;
import kkagong.be.global.metrics.RecentHttpResponseTimes;
import kkagong.be.global.room.RoomManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AdminStatisticsService {

  private final RecentGuestActivity guestActivity;
  private final RoomManager roomManager;
  private final RecentHttpResponseTimes httpResponseTimes;
  private final Clock clock;

  public AdminRealtimeStatisticsResponse getRealtime() {
    Instant measuredAt = clock.instant();
    // 조회 기준 시각 전 2분 창에서 정상 신호를 보낸 고유 게스트를 센다.
    long activeGuestCount = guestActivity.activeGuestCount(measuredAt);
    // 현재 열린 방은 기존 방 관리자의 집계값을 사용한다.
    int openRoomCount = roomManager.activeRoomCount();
    // 완료된 HTTP 요청의 최근 1시간 평균을 밀리초로 반환한다.
    Double averageHttpResponseMs = httpResponseTimes.averageResponseMs();

    return new AdminRealtimeStatisticsResponse(
        measuredAt, activeGuestCount, openRoomCount, averageHttpResponseMs);
  }
}
