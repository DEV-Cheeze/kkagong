package kkagong.be.domain.admin.repository;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import kkagong.be.domain.admin.entity.CaseEvidenceAudit.EvidenceType;
import kkagong.be.domain.admin.service.CaseEvidencePurgeCandidates.Material;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class CaseEvidencePurgeRepository {

  private final NamedParameterJdbcTemplate jdbc;

  public List<Material> findCandidates(Instant cutoff, long afterId, String afterType, int limit) {
    // DB에 남은 자료로 재시도 대상을 복원한다. ID가 같은 서로 다른 자료 종류도 다음 페이지에서 빠뜨리지 않는다.
    return jdbc.query("""
        SELECT candidate.evidence_type, candidate.case_id, candidate.evidence_id
        FROM (
          SELECT 'INQUIRY_ORIGINAL' AS evidence_type, i.id AS case_id, i.id AS evidence_id
          FROM inquiry i
          LEFT JOIN case_evidence_retention approval ON approval.inquiry_id = i.id
            AND approval.decision = 'APPROVED' AND approval.purge_at > :cutoff
          WHERE i.id >= :afterId AND i.guest_id IS NULL AND i.answered_at <= :cutoff
            AND i.original_purged_at IS NULL AND approval.id IS NULL
          UNION ALL
          SELECT 'REPORT_ORIGINAL', r.id, r.id
          FROM report r
          LEFT JOIN case_evidence_retention approval ON approval.report_id = r.id
            AND approval.decision = 'APPROVED' AND approval.purge_at > :cutoff
          WHERE r.id >= :afterId AND (r.reporter_guest_id IS NULL OR r.target_guest_id IS NULL)
            AND r.resolved_at <= :cutoff AND r.original_purged_at IS NULL AND approval.id IS NULL
          UNION ALL
          SELECT 'INQUIRY_ATTACHMENT', i.id, a.id
          FROM inquiry i
          JOIN inquiry_attachment a ON a.inquiry_id = i.id
          LEFT JOIN case_evidence_retention approval ON approval.inquiry_attachment_id = a.id
            AND approval.decision = 'APPROVED' AND approval.purge_at > :cutoff
          WHERE a.id >= :afterId AND i.guest_id IS NULL AND i.answered_at <= :cutoff
            AND (a.purge_started_at IS NOT NULL OR approval.id IS NULL)
        ) candidate
        WHERE (candidate.evidence_id, candidate.evidence_type) > (:afterId, :afterType)
        ORDER BY candidate.evidence_id, candidate.evidence_type
        LIMIT :limit
        """, Map.of("cutoff", cutoff.atOffset(ZoneOffset.UTC), "afterId", afterId, "afterType", afterType, "limit", limit),
        (row, index) -> new Material(EvidenceType.valueOf(row.getString("evidence_type")), row.getLong("case_id"),
            row.getLong("evidence_id")));
  }

  public void clearInquiryOriginal(long inquiryId, Instant purgedAt) {
    // 원문·답변·메모만 비운다. 문의 번호, 담당자, 상태와 처리 시각은 보존한다.
    jdbc.update("""
        UPDATE inquiry SET title = NULL, body = NULL, public_answer = NULL, internal_memo = NULL,
            original_purged_at = :purgedAt WHERE id = :id
        """, Map.of("id", inquiryId, "purgedAt", purgedAt.atOffset(ZoneOffset.UTC)));
  }

  public void clearReportOriginal(long reportId, Instant purgedAt) {
    // 신고 원문과 당시 화면 정보·자유 입력 내용을 비우고 사건 상태와 결과 분류를 보존한다.
    jdbc.update("""
        UPDATE report SET description = NULL, room_id = NULL, target_nickname = NULL, public_task_title = NULL,
            internal_review = NULL, public_result = NULL, original_purged_at = :purgedAt WHERE id = :id
        """, Map.of("id", reportId, "purgedAt", purgedAt.atOffset(ZoneOffset.UTC)));
  }
}
