package kkagong.be.domain.inquiry.controller;

import java.util.List;
import kkagong.be.domain.inquiry.dto.response.InquiryCreateResponse;
import kkagong.be.domain.inquiry.service.InquirySubmissionService;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/inquiries")
@RequiredArgsConstructor
public class InquiryController {

  private final InquirySubmissionService inquirySubmissionService;

  @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<InquiryCreateResponse> submitInquiry(
      @AuthenticationPrincipal Long guestId,
      @RequestParam("title") String title,
      @RequestParam("body") String body,
      @RequestParam(name = "attachments", required = false) List<MultipartFile> attachments) {
    // 쿠키로 확인한 게스트에게 문의를 연결하고, 저장이 끝난 뒤 문의 번호와 상태를 반환한다.
    return ApiResponse.create(inquirySubmissionService.submit(guestId, title, body, attachments));
  }
}
