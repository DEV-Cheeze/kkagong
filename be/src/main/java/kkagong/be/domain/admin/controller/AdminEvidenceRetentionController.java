package kkagong.be.domain.admin.controller;

import jakarta.validation.Valid;
import kkagong.be.domain.admin.dto.request.AdminEvidenceRetentionDecisionRequest;
import kkagong.be.domain.admin.dto.response.AdminEvidenceRetentionDecisionResponse;
import kkagong.be.domain.admin.dto.response.AdminEvidenceRetentionListResponse;
import kkagong.be.domain.admin.service.AdminEvidenceRetentionService;
import kkagong.be.global.response.ApiResponse;
import kkagong.be.global.security.OperatorPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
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
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/retention-proposals")
public class AdminEvidenceRetentionController {

  private final AdminEvidenceRetentionService evidenceRetentions;

  @GetMapping
  public ResponseEntity<ApiResponse<AdminEvidenceRetentionListResponse>> getPendingProposals(
      @AuthenticationPrincipal OperatorPrincipal administrator,
      @RequestParam(name = "page", defaultValue = "0") int page,
      @RequestParam(name = "size", defaultValue = "20") int size) {
    // 제안 사유가 담긴 관리자 응답은 캐시하지 않는다.
    var proposals = evidenceRetentions.getPendingProposals(administrator.getRole(), page, size);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(proposals));
  }

  @PostMapping("/{retentionId}/decision")
  public ApiResponse<AdminEvidenceRetentionDecisionResponse> decideProposal(
      @AuthenticationPrincipal OperatorPrincipal administrator, @PathVariable("retentionId") long retentionId,
      @Valid @RequestBody AdminEvidenceRetentionDecisionRequest request) {
    // 운영 세션에서 처리자를 가져오고 승인·반려와 사유가 저장된 결과를 반환한다.
    return ApiResponse.ok(evidenceRetentions.decideProposal(retentionId, administrator.getOperatorId(),
        administrator.getSessionVersion(), request.decision(), request.reason()));
  }
}
