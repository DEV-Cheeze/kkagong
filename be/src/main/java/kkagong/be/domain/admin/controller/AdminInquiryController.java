package kkagong.be.domain.admin.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import kkagong.be.domain.admin.dto.request.AdminEvidenceRetentionProposalRequest;
import kkagong.be.domain.admin.dto.request.AdminInquiryAnswerDraftRequest;
import kkagong.be.domain.admin.dto.request.AdminInquiryInternalMemoRequest;
import kkagong.be.domain.admin.dto.request.AdminInquiryReassignmentRequest;
import kkagong.be.domain.admin.dto.response.AdminEvidenceRetentionProposalResponse;
import kkagong.be.domain.admin.dto.response.AdminInquiryAnswerConfirmationResponse;
import kkagong.be.domain.admin.dto.response.AdminInquiryAssignmentResponse;
import kkagong.be.domain.admin.dto.response.AdminInquiryDetailResponse;
import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse;
import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse.Assignee;
import kkagong.be.domain.admin.service.AdminEvidenceRetentionService;
import kkagong.be.domain.admin.service.AdminInquiryService;
import kkagong.be.domain.inquiry.controller.InquiryAttachmentDownloadResponse;
import kkagong.be.domain.inquiry.service.InquiryAttachmentDownloadService;
import kkagong.be.global.response.ApiResponse;
import kkagong.be.global.security.OperatorPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/inquiries")
public class AdminInquiryController {

  private final AdminInquiryService adminInquiries;
  private final AdminEvidenceRetentionService evidenceRetentions;
  private final InquiryAttachmentDownloadService attachmentDownloads;
  private final InquiryAttachmentDownloadResponse attachmentResponses;

  @GetMapping
  public ApiResponse<AdminInquiryListResponse> getInquiries(
      @RequestParam(name = "title", required = false) String title,
      @RequestParam(name = "authorNickname", required = false) String authorNickname,
      @RequestParam(name = "guestId", required = false) Long authorGuestId,
      @RequestParam(name = "inquiryId", required = false) Long inquiryId,
      @RequestParam(name = "page", defaultValue = "0") int page,
      @RequestParam(name = "size", defaultValue = "20") int size) {
    // 운영 세션으로 인증한 관리자와 매니저에게 문의 요약과 페이지 정보를 반환한다.
    return ApiResponse.ok(adminInquiries.getInquiries(title, authorNickname, authorGuestId, inquiryId, page, size));
  }

  @GetMapping("/assignee-candidates")
  public ApiResponse<List<Assignee>> getAssigneeCandidates() {
    // 관리자 화면의 담당자 선택에 필요한 운영자 ID, 역할, 표시명을 반환한다.
    return ApiResponse.ok(adminInquiries.getAssigneeCandidates());
  }

  @GetMapping("/{inquiryId}")
  public ApiResponse<AdminInquiryDetailResponse> getInquiry(
      @AuthenticationPrincipal OperatorPrincipal operator, @PathVariable("inquiryId") Long inquiryId) {
    // 운영 세션의 운영자 ID와 역할로 문의 상세의 열람 권한을 확인한다.
    return ApiResponse.ok(adminInquiries.getInquiry(inquiryId, operator.getOperatorId(), operator.getRole()));
  }

  @PutMapping("/{inquiryId}/assignee")
  public ApiResponse<AdminInquiryAssignmentResponse> assignToSelf(
      @AuthenticationPrincipal OperatorPrincipal operator, @PathVariable("inquiryId") Long inquiryId) {
    // 운영 세션에 인증된 운영자를 최초 담당자로 지정한다.
    return ApiResponse.ok(adminInquiries.assignToSelf(inquiryId, operator.getOperatorId(), operator.getSessionVersion()));
  }

  @PatchMapping("/{inquiryId}/assignee")
  public ApiResponse<AdminInquiryAssignmentResponse> reassign(
      @AuthenticationPrincipal OperatorPrincipal administrator, @PathVariable("inquiryId") Long inquiryId,
      @Valid @RequestBody AdminInquiryReassignmentRequest request) {
    // 조치한 관리자는 운영 세션에서 확인하고, 요청에서 새 담당자와 필수 사유를 받는다.
    return ApiResponse.ok(adminInquiries.reassign(inquiryId, administrator.getOperatorId(), administrator.getRole(),
        administrator.getSessionVersion(), request.assigneeOperatorId(), request.reason()));
  }

  @PatchMapping("/{inquiryId}/answer-draft")
  public ApiResponse<Void> saveAnswerDraft(
      @AuthenticationPrincipal OperatorPrincipal operator, @PathVariable("inquiryId") Long inquiryId,
      @Valid @RequestBody AdminInquiryAnswerDraftRequest request) {
    // 운영 세션의 운영자 ID로 현재 담당자를 확인하고 검증한 초안만 넘긴다.
    adminInquiries.saveAnswerDraft(inquiryId, operator.getOperatorId(), operator.getSessionVersion(),
        request.answerDraft());
    return ApiResponse.ok_noContent();
  }

  @PatchMapping("/{inquiryId}/internal-memo")
  public ApiResponse<Void> saveInternalMemo(
      @AuthenticationPrincipal OperatorPrincipal operator, @PathVariable("inquiryId") Long inquiryId,
      @Valid @RequestBody AdminInquiryInternalMemoRequest request) {
    // 내부 메모 저장은 별도 요청으로 처리해 답변 초안과 독립적으로 갱신한다.
    adminInquiries.saveInternalMemo(inquiryId, operator.getOperatorId(), operator.getSessionVersion(),
        request.internalMemo());
    return ApiResponse.ok_noContent();
  }

  @PostMapping("/{inquiryId}/answer/confirm")
  public ApiResponse<AdminInquiryAnswerConfirmationResponse> confirmAnswer(
      @AuthenticationPrincipal OperatorPrincipal operator, @PathVariable("inquiryId") Long inquiryId) {
    // 운영 세션의 담당자가 이미 저장한 초안을 확정하고 최종 답변을 반환한다.
    return ApiResponse.ok(adminInquiries.confirmAnswer(inquiryId, operator.getOperatorId(),
        operator.getSessionVersion()));
  }

  @PostMapping("/{inquiryId}/retention-proposals")
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<AdminEvidenceRetentionProposalResponse> proposeRetention(
      @AuthenticationPrincipal OperatorPrincipal operator, @PathVariable("inquiryId") long inquiryId,
      @Valid @RequestBody AdminEvidenceRetentionProposalRequest request) {
    // 인증된 매니저와 검증한 사유를 넘겨 문의 원문의 보관 제안을 생성한다.
    return ApiResponse.create(evidenceRetentions.proposeInquiry(inquiryId, operator.getOperatorId(),
        operator.getSessionVersion(), request.reason()));
  }

  @PostMapping("/{inquiryId}/attachments/{attachmentId}/retention-proposals")
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<AdminEvidenceRetentionProposalResponse> proposeAttachmentRetention(
      @AuthenticationPrincipal OperatorPrincipal operator, @PathVariable("inquiryId") long inquiryId,
      @PathVariable("attachmentId") long attachmentId,
      @Valid @RequestBody AdminEvidenceRetentionProposalRequest request) {
    // 문의와 첨부 ID를 함께 전달해 지정한 파일 하나에만 제안을 생성한다.
    return ApiResponse.create(evidenceRetentions.proposeAttachment(inquiryId, attachmentId,
        operator.getOperatorId(), operator.getSessionVersion(), request.reason()));
  }

  @GetMapping("/{inquiryId}/attachments/{attachmentId}")
  public ResponseEntity<InputStreamResource> downloadAttachment(
      @AuthenticationPrincipal OperatorPrincipal operator,
      @PathVariable("inquiryId") Long inquiryId,
      @PathVariable("attachmentId") Long attachmentId,
      HttpServletRequest request) {
    // 운영 세션의 역할과 현재 담당자로 열람 권한을 확인한 뒤 문의에 속한 첨부만 스트리밍한다.
    var attachment = attachmentDownloads.getOperatorAttachment(inquiryId, attachmentId,
        operator.getOperatorId(), operator.getRole());
    return attachmentResponses.create(attachment, request.getMethod());
  }
}
