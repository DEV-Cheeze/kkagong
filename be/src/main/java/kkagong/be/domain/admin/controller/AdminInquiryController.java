package kkagong.be.domain.admin.controller;

import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse;
import kkagong.be.domain.admin.service.AdminInquiryService;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/inquiries")
public class AdminInquiryController {

  private final AdminInquiryService adminInquiries;

  @GetMapping
  public ApiResponse<AdminInquiryListResponse> getInquiries(
      @RequestParam(name = "title", required = false) String title,
      @RequestParam(name = "authorNickname", required = false) String authorNickname,
      @RequestParam(name = "inquiryId", required = false) Long inquiryId,
      @RequestParam(name = "page", defaultValue = "0") int page,
      @RequestParam(name = "size", defaultValue = "20") int size) {
    // 운영 세션으로 인증한 관리자와 매니저에게 문의 요약과 페이지 정보를 반환한다.
    return ApiResponse.ok(adminInquiries.getInquiries(title, authorNickname, inquiryId, page, size));
  }
}
