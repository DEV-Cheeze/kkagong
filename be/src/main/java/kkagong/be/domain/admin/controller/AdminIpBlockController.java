package kkagong.be.domain.admin.controller;

import jakarta.validation.Valid;
import kkagong.be.domain.admin.dto.request.AdminIpBlockReleaseRequest;
import kkagong.be.domain.admin.dto.request.AdminIpBlockRequest;
import kkagong.be.domain.admin.dto.response.AdminIpBlockHistoryResponse;
import kkagong.be.domain.admin.dto.response.AdminIpBlockResponse;
import kkagong.be.domain.admin.service.AdminIpBlockService;
import kkagong.be.global.response.ApiResponse;
import kkagong.be.global.security.OperatorPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("postgresql")
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/ip-blocks")
public class AdminIpBlockController {

  private final AdminIpBlockService ipBlocks;

  @GetMapping("/history")
  public ResponseEntity<ApiResponse<AdminIpBlockHistoryResponse>> getHistory(
      @AuthenticationPrincipal OperatorPrincipal administrator,
      @RequestParam(name = "page", defaultValue = "0") int page,
      @RequestParam(name = "size", defaultValue = "20") int size) {
    // 감사 사유가 포함된 응답은 관리자에게 전달하고 캐시 저장을 막는다.
    var history = ipBlocks.getHistory(administrator.getRole(), page, size);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(history));
  }

  @PostMapping
  public ResponseEntity<ApiResponse<AdminIpBlockResponse>> block(
      @AuthenticationPrincipal OperatorPrincipal administrator, @Valid @RequestBody AdminIpBlockRequest request) {
    // 관리자 세션에서 조치 실행자를 가져와 차단 규칙과 감사 이력을 저장한다.
    var block = ipBlocks.block(administrator.getOperatorId(), administrator.getRole(), request);
    return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
        .body(ApiResponse.create(block));
  }

  @PostMapping("/{blockId}/release")
  public ResponseEntity<ApiResponse<AdminIpBlockResponse>> release(
      @AuthenticationPrincipal OperatorPrincipal administrator, @PathVariable("blockId") long blockId,
      @Valid @RequestBody AdminIpBlockReleaseRequest request) {
    // 해제와 감사 이력이 커밋되면 변경된 규칙을 반환한다.
    var block = ipBlocks.release(administrator.getOperatorId(), administrator.getRole(), blockId, request.reason());
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(block));
  }
}
