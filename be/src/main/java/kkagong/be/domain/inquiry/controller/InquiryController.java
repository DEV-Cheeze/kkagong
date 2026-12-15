package kkagong.be.domain.inquiry.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import kkagong.be.domain.inquiry.dto.response.InquiryCreateResponse;
import kkagong.be.domain.inquiry.dto.response.InquiryDetailResponse;
import kkagong.be.domain.inquiry.dto.response.InquiryListResponse;
import kkagong.be.domain.inquiry.service.InquiryAttachmentDownloadService;
import kkagong.be.domain.inquiry.service.InquiryQueryService;
import kkagong.be.domain.inquiry.service.InquirySubmissionService;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
  private final InquiryQueryService inquiryQueryService;
  private final InquiryAttachmentDownloadService attachmentDownloads;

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

  @GetMapping
  public ApiResponse<InquiryListResponse> getInquiries(
      @AuthenticationPrincipal Long guestId,
      @RequestParam(name = "page", defaultValue = "0") int page,
      @RequestParam(name = "size", defaultValue = "20") int size) {
    // 쿠키에서 확인한 게스트의 문의 요약과 페이지 정보를 반환한다.
    return ApiResponse.ok(inquiryQueryService.getInquiries(guestId, page, size));
  }

  @GetMapping("/{inquiryId}")
  public ApiResponse<InquiryDetailResponse> getInquiry(
      @AuthenticationPrincipal Long guestId, @PathVariable("inquiryId") Long inquiryId) {
    // 같은 게스트가 접수한 문의의 상세와 확정 답변을 반환한다.
    return ApiResponse.ok(inquiryQueryService.getInquiry(guestId, inquiryId));
  }

  @GetMapping("/{inquiryId}/attachments/{attachmentId}")
  public ResponseEntity<InputStreamResource> downloadAttachment(
      @AuthenticationPrincipal Long guestId,
      @PathVariable("inquiryId") Long inquiryId,
      @PathVariable("attachmentId") Long attachmentId,
      HttpServletRequest request) {
    // 쿠키로 확인한 게스트의 문의에 첨부가 속하는지 먼저 확인한다.
    var attachment = attachmentDownloads.getOwnedAttachment(guestId, inquiryId, attachmentId);

    // 저장할 때 확인한 형식과 크기, UTF-8 원본 파일명을 다운로드 헤더에 담는다.
    var disposition = ContentDisposition.attachment()
        .filename(attachment.getOriginalFilename(), StandardCharsets.UTF_8)
        .build();
    var response = ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
        .contentType(MediaType.parseMediaType(attachment.getContentType()))
        .contentLength(attachment.getSizeBytes())
        .cacheControl(CacheControl.noStore());

    // HEAD는 소유권을 확인한 뒤 파일 헤더만 반환한다.
    if (HttpMethod.HEAD.matches(request.getMethod())) {
      return response.build();
    }

    // MVC가 비공개 S3 스트림을 응답에 복사하고 전송 후 닫는다.
    return response.body(attachmentDownloads.openContent(attachment));
  }
}
