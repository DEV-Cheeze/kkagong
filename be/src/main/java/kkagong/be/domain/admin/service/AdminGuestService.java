package kkagong.be.domain.admin.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import java.util.stream.Collectors;
import kkagong.be.domain.admin.dto.response.AdminGuestDetailResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestDetailResponse.DailyFocusItem;
import kkagong.be.domain.admin.dto.response.AdminGuestDetailResponse.FocusSaveStatus;
import kkagong.be.domain.admin.dto.response.AdminGuestListResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestListResponse.GuestItem;
import kkagong.be.domain.admin.enums.GuestRole;
import kkagong.be.domain.admin.repository.AdminGuestQueryRepository;
import kkagong.be.domain.admin.repository.AdminGuestQueryRepository.GuestListRow;
import kkagong.be.domain.guest.dto.GuestProfile;
import kkagong.be.domain.guest.repository.DailyFocusRepository;
import kkagong.be.domain.guest.repository.DailyFocusRepository.SavedFocusRow;
import kkagong.be.domain.guest.repository.GuestLastAccessIpRepository;
import kkagong.be.domain.guest.service.InMemoryVisitStore;
import kkagong.be.domain.guest.service.InMemoryVisitStore.PendingDailyFocus;
import kkagong.be.domain.room.dto.response.RoomStateResponse.PublicTimer;
import kkagong.be.domain.room.service.RoomService;
import kkagong.be.domain.timer.service.TimerService;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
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
  private final DailyFocusRepository dailyFocusRepository;
  private final InMemoryVisitStore visitStore;
  private final RoomService roomService;
  private final TimerService timerService;
  private final Clock clock;
  private final Optional<GuestLastAccessIpRepository> lastAccessIps;

  @Transactional(readOnly = true)
  public AdminGuestListResponse getGuests(String nickname, Long guestId, int page, int size) {
    // 페이지 범위와 JPA가 지원하는 오프셋을 확인한다.
    if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (long) page * size > Integer.MAX_VALUE) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 닉네임은 앞뒤 공백을 제거한 뒤 부분 검색하고, ID는 입력된 값과 정확히 일치시킨다.
    String keyword = nickname == null ? "" : nickname.strip();
    var result = guests.findGuests(keyword, guestId, PageRequest.of(page, size))
        .map(row -> new GuestItem(row.getGuestId(), row.getNickname(), roleOf(row),
            row.getCreatedAt(), row.getLastSeenAt(), row.getExpiresAt()));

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
    var timer = PublicTimer.from(timerSnapshot.state().orElse(null), guest.getFocusMinutes(),
        timerSnapshot.serverNow());
    var dailyFocus = getDailyFocus(guestId);

    // 현재 배정에 따라 공동 모드의 방·좌석 정보 또는 개인 모드를 반환한다.
    var membership = roomService.getMembership(guestId);

    // 유효한 최신 IP가 조회되면 마스킹된 주소와 수집 시각을 함께 반환한다.
    var lastAccessIp = lastAccessIps
        .flatMap(repository -> repository.findCurrentMaskedIp(guestId, clock.instant()))
        .orElse(null);

    return new AdminGuestDetailResponse(guest.getGuestId(), profile, roleOf(guest),
        guest.getCreatedAt(), guest.getLastSeenAt(), lastAccessIp, guest.getExpiresAt(), membership, timer,
        dailyFocus);
  }

  private List<DailyFocusItem> getDailyFocus(Long guestId) {
    while (true) {
      // DB는 게스트 락 밖에서 읽고, 메모리 복사까지 저장 반영이 겹쳤을 때만 다시 조회한다.
      long persistenceVersion = visitStore.focusPersistenceVersion(guestId);
      var savedRows = dailyFocusRepository.findSavedTotalsByGuestId(guestId);
      var pendingByDate = visitStore.snapshotPendingFocus(guestId);
      if (persistenceVersion != visitStore.focusPersistenceVersion(guestId)) {
        continue;
      }

      var savedByDate = savedRows.stream()
          .collect(Collectors.toMap(SavedFocusRow::getFocusDate, SavedFocusRow::getTotalFocusMs));
      // 아직 DB 행이 없는 날짜도 포함해 최신 날짜부터 표시한다.
      var dates = new TreeSet<LocalDate>(Comparator.reverseOrder());
      dates.addAll(savedByDate.keySet());
      dates.addAll(pendingByDate.keySet());
      return dates.stream()
          .map(date -> toDailyFocusItem(date, savedByDate.getOrDefault(date, 0L), pendingByDate.get(date)))
          .toList();
    }
  }

  private DailyFocusItem toDailyFocusItem(LocalDate date, long dbMs, PendingDailyFocus pending) {
    if (pending == null) {
      return new DailyFocusItem(date, dbMs, dbMs, 0L, FocusSaveStatus.SAVED);
    }

    // DB가 배치 결과를 이미 반영했다면 캐시의 이전 미저장분과 겹치는 시간을 한 번만 센다.
    long baselineMs = pending.persistedMs().orElse(dbMs);
    long savedMs = Math.max(dbMs, baselineMs);
    long totalMs = Math.max(savedMs, Math.addExact(baselineMs, pending.unpersistedMs()));
    long pendingMs = totalMs - savedMs;

    // 여전히 미저장분이 남은 날짜에서 정기 저장 대기와 재시도 대기를 구분한다.
    FocusSaveStatus pendingStatus = pending.retryPending()
        ? FocusSaveStatus.RETRY_PENDING : FocusSaveStatus.PENDING;
    FocusSaveStatus status = pendingMs == 0L ? FocusSaveStatus.SAVED : pendingStatus;
    return new DailyFocusItem(date, totalMs, savedMs, pendingMs, status);
  }

  private GuestRole roleOf(GuestListRow row) {
    return row.getManagerOperatorId() == null ? GuestRole.USER : GuestRole.MANAGER;
  }
}
