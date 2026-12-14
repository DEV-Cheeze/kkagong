package kkagong.be.domain.admin.service;

import kkagong.be.domain.admin.dto.response.AdminGuestListResponse;
import kkagong.be.domain.admin.dto.response.AdminGuestListResponse.GuestItem;
import kkagong.be.domain.admin.enums.GuestRole;
import kkagong.be.domain.admin.repository.AdminGuestQueryRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminGuestService {

  private static final int MAX_PAGE_SIZE = 100;

  private final AdminGuestQueryRepository guests;

  @Transactional(readOnly = true)
  public AdminGuestListResponse getGuests(String nickname, Long guestId, int page, int size) {
    // 페이지 범위와 JPA가 지원하는 오프셋을 확인한다.
    if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (long) page * size > Integer.MAX_VALUE) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 닉네임은 앞뒤 공백을 제거한 뒤 부분 검색하고, ID는 입력된 값과 정확히 일치시킨다.
    String keyword = nickname == null ? "" : nickname.strip();
    var result = guests.findGuests(keyword, guestId, PageRequest.of(page, size))
        .map(row -> new GuestItem(row.getGuestId(), row.getNickname(),
            row.getManagerOperatorId() == null ? GuestRole.USER : GuestRole.MANAGER,
            row.getCreatedAt(), row.getLastSeenAt(), row.getExpiresAt()));

    return new AdminGuestListResponse(result.getContent(), result.getNumber(), result.getSize(),
        result.getTotalElements(), result.getTotalPages());
  }
}
