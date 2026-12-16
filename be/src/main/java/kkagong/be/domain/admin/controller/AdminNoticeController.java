package kkagong.be.domain.admin.controller;

import jakarta.validation.Valid;
import kkagong.be.domain.admin.dto.request.AdminNoticeCreateRequest;
import kkagong.be.domain.admin.dto.request.AdminNoticeStatusRequest;
import kkagong.be.domain.admin.dto.request.AdminNoticeUpdateRequest;
import kkagong.be.domain.admin.dto.response.AdminNoticeDetailResponse;
import kkagong.be.domain.admin.dto.response.AdminNoticeListResponse;
import kkagong.be.domain.admin.service.AdminNoticeService;
import kkagong.be.domain.notice.enums.NoticeStatus;
import kkagong.be.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/notices")
public class AdminNoticeController {

  private final AdminNoticeService notices;

  @GetMapping
  public ApiResponse<AdminNoticeListResponse> getNotices(
      @RequestParam(name = "status", required = false) NoticeStatus status,
      @RequestParam(name = "page", defaultValue = "0") int page,
      @RequestParam(name = "size", defaultValue = "20") int size) {
    return ApiResponse.ok(notices.getNotices(status, page, size));
  }

  @GetMapping("/{noticeId}")
  public ApiResponse<AdminNoticeDetailResponse> getNotice(@PathVariable("noticeId") long noticeId) {
    return ApiResponse.ok(notices.getNotice(noticeId));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public ApiResponse<AdminNoticeDetailResponse> create(@Valid @RequestBody AdminNoticeCreateRequest request) {
    return ApiResponse.create(notices.create(request.title(), request.body()));
  }

  @PatchMapping("/{noticeId}")
  public ApiResponse<AdminNoticeDetailResponse> update(@PathVariable("noticeId") long noticeId,
      @RequestBody AdminNoticeUpdateRequest request) {
    return ApiResponse.ok(notices.update(noticeId, request.getTitle(), request.getBody()));
  }

  @PatchMapping("/{noticeId}/status")
  public ApiResponse<AdminNoticeDetailResponse> changeStatus(@PathVariable("noticeId") long noticeId,
      @Valid @RequestBody AdminNoticeStatusRequest request) {
    return ApiResponse.ok(notices.changeStatus(noticeId, request.status()));
  }

  @DeleteMapping("/{noticeId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@PathVariable("noticeId") long noticeId) {
    notices.delete(noticeId);
  }
}
