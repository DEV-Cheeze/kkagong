package kkagong.be.domain.admin.service;

import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse;
import kkagong.be.domain.admin.repository.AdminInquiryQueryRepository;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminInquiryService {

  private static final int MAX_PAGE_SIZE = 100;

  private final AdminInquiryQueryRepository inquiryQueries;

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public AdminInquiryListResponse getInquiries(String title, String authorNickname, Long inquiryId, int page, int size) {
    // 페이지 범위와 문의 번호를 검증한다.
    if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (inquiryId != null && inquiryId < 1)) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 검색어의 앞뒤 공백을 제거하고 목록과 전체 건수를 같은 DB 스냅샷에서 읽는다.
    String titleKeyword = title == null ? "" : title.strip();
    String authorKeyword = authorNickname == null ? "" : authorNickname.strip();
    var result = inquiryQueries.findInquiries(titleKeyword, authorKeyword, inquiryId, PageRequest.of(page, size));
    return new AdminInquiryListResponse(result.getContent(), result.getNumber(), result.getSize(),
        result.getTotalElements(), result.getTotalPages());
  }
}
