package kkagong.be.domain.admin.service;

import kkagong.be.domain.admin.dto.response.AdminReportListResponse;
import kkagong.be.domain.admin.repository.AdminReportQueryRepository;
import kkagong.be.domain.report.enums.ReportStatus;
import kkagong.be.domain.report.enums.ReportType;
import kkagong.be.global.exception.ErrorCode;
import kkagong.be.global.exception.ErrorException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminReportService {

  private static final int MAX_PAGE_SIZE = 100;

  private final AdminReportQueryRepository reportQueries;

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public AdminReportListResponse getReports(Long reportId, Long targetGuestId, String targetNickname,
      ReportType type, ReportStatus status, int page, int size) {
    // 조회하기 전에 페이지 범위와 검색에 사용할 식별자를 확인한다.
    if (page < 0 || size < 1 || size > MAX_PAGE_SIZE
        || (reportId != null && reportId < 1) || (targetGuestId != null && targetGuestId < 1)) {
      throw new ErrorException(ErrorCode.INVALID_REQUEST);
    }

    // 대상 닉네임의 앞뒤 공백을 제거하고 목록과 전체 건수를 같은 DB 스냅샷에서 읽는다.
    String nicknameKeyword = targetNickname == null ? "" : targetNickname.strip();
    var result = reportQueries.findReports(reportId, targetGuestId, nicknameKeyword, type, status,
        PageRequest.of(page, size));
    return new AdminReportListResponse(result.getContent(), result.getNumber(), result.getSize(),
        result.getTotalElements(), result.getTotalPages());
  }
}
