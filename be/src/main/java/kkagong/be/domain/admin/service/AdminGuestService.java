package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import kkagong.be.domain.admin.dto.response.AdminGuestDetailResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestListResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestListResponse.GuestItem;
import kkagong.be.domain.admin.enums.GuestRole;
import kkagong.be.domain.admin.repository.AdminGuestQueryRepository;
import kkagong.be.domain.admin.repository.AdminGuestQueryRepository.GuestListRow;
import kkagong.be.domain.guest.dto.GuestProfile;
import kkagong.be.domain.guest.repository.GuestLastAccessIpRepository;
import kkagong.be.domain.room.dto.response.RoomStateResponse.PublicTimer;
import kkagong.be.domain.room.service.RoomService;
import kkagong.be.domain.sanction.enums.GuestAccessScope;
import kkagong.be.domain.timer.service.TimerService;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import kkagong.be.global.stomp.GuestStompSessionRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminGuestService {

  private static final int MAX_PAGE_SIZE = 100;

  private final AdminGuestQueryRepository guests;
  private final AdminDailyFocusService dailyFocusService;
  private final RoomService roomService;
  private final TimerService timerService;
  private final GuestStompSessionRegistry guestSessions;
  private final Clock clock;
  private final Optional<GuestLastAccessIpRepository> lastAccessIps;

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public AdminGuestListResponse getGuests(String nickname, Long guestId, Boolean hasInquiry,
      GuestAccessScope sanctionStatus, int page, int size) {
    // 페이지 범위와 JPA가 지원하는 오프셋을 확인한다.
    if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (long) page * size > Integer.MAX_VALUE) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 닉네임은 앞뒤 공백을 제거한 뒤 부분 검색하고, ID는 입력된 값과 정확히 일치시킨다.
    String keyword = nickname == null ? "" : nickname.strip();
    // 목록과 전체 건수는 같은 조회 시각과 스냅샷으로 제한 상태를 판단한다.
    var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var serverZone = ZoneId.systemDefault();
    var result = guests.findGuests(keyword, guestId, hasInquiry, sanctionStatus == null ? null : sanctionStatus.name(),
        now, PageRequest.of(page, size))
        .map(row -> new GuestItem(row.getGuestId(), row.getNickname(), roleOf(row),
            guestSessions.isGuestConnected(row.getGuestId(), now),
            row.getCreatedAt().atZone(serverZone).toInstant(),
            row.getLastSeenAt().atZone(serverZone).toInstant(),
            row.getExpiresAt().atZone(serverZone).toInstant()));

    return new AdminGuestListResponse(result.getContent(), result.getNumber(), result.getSize(),
        result.getTotalElements(), result.getTotalPages());
  }

  @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
  public AdminGuestDetailResponse getGuestDetail(Long guestId) {
    // 대상 게스트를 확인하고 프로필과 접속 시각을 읽는다.
    var guest = guests.findGuestDetail(guestId)
        .orElseThrow(() -> new ErrorException(ErrorCode.ADMIN_TARGET_GUEST_NOT_FOUND));
    var profile = new GuestProfile(guest.getNickname(), guest.getCharacterType(), guest.getDrinkType());

    // 무응답과 자연 종료를 먼저 반영해 이번 조회에서 정산된 시간도 상세에 포함한다.
    var timerSnapshot = timerService.getCurrentTimer(guestId);
    var timer = PublicTimer.from(timerSnapshot.state().orElse(null), guest.getFocusSeconds(),
        timerSnapshot.serverNow());
    var dailyFocus = dailyFocusService.getDailyFocus(guestId);

    // 현재 배정에 따라 공동 모드의 방·좌석 정보 또는 개인 모드를 반환한다.
    var membership = roomService.getMembership(guestId);

    // 유효한 최신 IP가 조회되면 마스킹된 주소와 수집 시각을 함께 반환한다.
    var lastAccessIp = lastAccessIps
        .flatMap(repository -> repository.findCurrentMaskedIp(guestId, clock.instant()))
        .orElse(null);

    // 서버 로컬 시각으로 읽은 값을 UTC 절대 시각으로 변환해 응답한다.
    var serverZone = ZoneId.systemDefault();
    return new AdminGuestDetailResponse(guest.getGuestId(), profile, roleOf(guest),
        guestSessions.isGuestConnected(guestId, timerSnapshot.serverNow()),
        guest.getCreatedAt().atZone(serverZone).toInstant(),
        guest.getLastSeenAt().atZone(serverZone).toInstant(), lastAccessIp,
        guest.getExpiresAt().atZone(serverZone).toInstant(), membership, timer, dailyFocus);
  }

  private GuestRole roleOf(GuestListRow row) {
    return row.getManagerOperatorId() == null ? GuestRole.USER : GuestRole.MANAGER;
  }
}
