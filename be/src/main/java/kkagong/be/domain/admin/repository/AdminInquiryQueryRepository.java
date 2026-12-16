package kkagong.be.domain.admin.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse.Assignee;
import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse.Author;
import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse.InquiryItem;
import kkagong.be.domain.admin.entity.CaseEvidenceRetention;
import kkagong.be.domain.admin.enums.OperatorRole;
import kkagong.be.domain.inquiry.dto.response.InquiryDetailResponse.AttachmentItem;
import kkagong.be.domain.inquiry.enums.InquiryStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class AdminInquiryQueryRepository {

  private static final String ASSIGNEE_COLUMNS = """
      assignee.id AS assignee_id, assignee.role AS assignee_role,
      CASE WHEN assignee.role = 'ADMIN' THEN '관리자' ELSE assignee_guest.nickname END AS assignee_display_name
      """;

  private static final String INQUIRY_SUMMARY_COLUMNS = """
      i.id, i.status, i.created_at, i.answered_at, (i.guest_id IS NULL) AS account_deleted,
      author.guest_id AS author_id, author.nickname AS author_nickname,
      """ + ASSIGNEE_COLUMNS;

  private static final String INQUIRY_WITH_PARTICIPANTS = """
      FROM inquiry i
      LEFT JOIN guest author ON author.guest_id = i.guest_id
      LEFT JOIN operator_account assignee ON assignee.id = i.assignee_operator_id
      LEFT JOIN guest assignee_guest ON assignee_guest.guest_id = assignee.guest_id
      """;

  // 삭제된 작성자는 ID·닉네임 검색에서 제외하고, 문의 번호는 계정 삭제 이후에도 검색할 수 있게 한다.
  private static final String SEARCH_CONDITIONS = """
      WHERE i.id = COALESCE(:inquiryId, i.id)
        AND (:authorGuestId IS NULL OR i.guest_id = :authorGuestId)
        AND (:title = '' OR (i.guest_id IS NOT NULL AND POSITION(LOWER(:title) IN LOWER(i.title)) > 0))
        AND (:authorNickname = '' OR (i.guest_id IS NOT NULL
          AND POSITION(LOWER(:authorNickname) IN LOWER(author.nickname)) > 0))
      """;

  private final NamedParameterJdbcTemplate jdbc;
  private final Clock clock;

  public Page<InquiryItem> findInquiries(String title, String authorNickname, Long authorGuestId, Long inquiryId,
      Pageable pageable) {
    var parameters = new MapSqlParameterSource()
        .addValue("title", title)
        .addValue("authorNickname", authorNickname)
        .addValue("authorGuestId", authorGuestId, Types.BIGINT)
        .addValue("inquiryId", inquiryId, Types.BIGINT)
        .addValue("limit", pageable.getPageSize())
        .addValue("offset", pageable.getOffset());

    // 삭제된 계정의 문의도 운영 목록에 남기고 자유 입력 제목과 작성자 정보를 가린다.
    var inquiries = jdbc.query("SELECT " + INQUIRY_SUMMARY_COLUMNS + """
        , CASE WHEN i.guest_id IS NOT NULL THEN i.title END AS title
        """ + INQUIRY_WITH_PARTICIPANTS + SEARCH_CONDITIONS + """
        ORDER BY i.id DESC
        LIMIT :limit OFFSET :offset
        """, parameters, (row, index) -> readInquiryItem(row, row.getString("title")));

    // 전체 건수가 필요한 페이지에서는 목록과 같은 검색 조건으로 센다.
    return PageableExecutionUtils.getPage(inquiries, pageable, () -> jdbc.queryForObject("""
        SELECT count(*)
        FROM inquiry i
        LEFT JOIN guest author ON author.guest_id = i.guest_id
        """ + SEARCH_CONDITIONS, parameters, Long.class));
  }

  public List<Assignee> findAssigneeCandidates() {
    // 문의 배정 이력과 관계없이 재배정에 사용할 수 있는 활성 운영자를 조회한다.
    return jdbc.query("SELECT " + ASSIGNEE_COLUMNS + """
        FROM operator_account assignee
        LEFT JOIN guest assignee_guest ON assignee_guest.guest_id = assignee.guest_id
        WHERE assignee.enabled = true
        ORDER BY assignee.id
        """, (row, index) -> readAssignee(row));
  }

  public Optional<InquiryDetailRow> findAccessibleInquiry(long inquiryId, long operatorId, boolean administrator) {
    // 현재 담당자 또는 관리자의 요청에 한해 원문과 첨부별 승인 기한을 같은 조회로 읽는다.
    return jdbc.query("SELECT " + INQUIRY_SUMMARY_COLUMNS + """
        , i.title, i.body, i.public_answer, i.internal_memo, i.assigned_at, i.original_purged_at,
            original_retention.purge_at AS original_purge_at, attachment_retention.purge_at AS attachment_purge_at,
            attachment.id AS attachment_id, attachment.original_filename, attachment.content_type,
            attachment.size_bytes
        """ + INQUIRY_WITH_PARTICIPANTS + """
        LEFT JOIN case_evidence_retention original_retention
          ON original_retention.inquiry_id = i.id AND original_retention.decision = 'APPROVED'
        LEFT JOIN inquiry_attachment attachment ON attachment.inquiry_id = i.id AND attachment.purge_started_at IS NULL
        LEFT JOIN case_evidence_retention attachment_retention
          ON attachment_retention.inquiry_attachment_id = attachment.id AND attachment_retention.decision = 'APPROVED'
        WHERE i.id = :inquiryId
          AND (:administrator OR i.assignee_operator_id = :operatorId)
        ORDER BY attachment.attachment_order
        """, Map.of("inquiryId", inquiryId, "operatorId", operatorId, "administrator", administrator), rows -> {
      if (!rows.next()) {
        return Optional.empty();
      }

      // 원문과 모든 첨부를 같은 시각에 판정하되 각자 승인받은 기한을 사용한다.
      Instant now = clock.instant();
      boolean accountDeleted = rows.getBoolean("account_deleted");
      Instant answeredAt = readInstant(rows, "answered_at");
      boolean originalReadable = readInstant(rows, "original_purged_at") == null
          && CaseEvidenceRetention.allowsReadAt(accountDeleted, answeredAt, readInstant(rows, "original_purge_at"), now);
      var summary = readInquiryItem(rows, originalReadable ? rows.getString("title") : null);
      String body = originalReadable ? rows.getString("body") : null;
      String publicAnswer = originalReadable ? rows.getString("public_answer") : null;
      String internalMemo = originalReadable ? rows.getString("internal_memo") : null;
      Instant assignedAt = readInstant(rows, "assigned_at");

      // 열람할 수 있는 첨부만 등록 순서대로 담고, 모두 가려지면 빈 목록을 반환한다.
      List<AttachmentItem> attachments = new ArrayList<>();
      do {
        Long attachmentId = rows.getObject("attachment_id", Long.class);
        if (attachmentId != null && CaseEvidenceRetention.allowsReadAt(accountDeleted, answeredAt,
            readInstant(rows, "attachment_purge_at"), now)) {
          attachments.add(new AttachmentItem(attachmentId, rows.getString("original_filename"),
              rows.getString("content_type"), rows.getLong("size_bytes")));
        }
      } while (rows.next());

      return Optional.of(new InquiryDetailRow(summary, body, publicAnswer, internalMemo, assignedAt,
          List.copyOf(attachments)));
    });
  }

  private static InquiryItem readInquiryItem(ResultSet row, String title) throws SQLException {
    Long authorId = row.getObject("author_id", Long.class);
    var author = authorId == null ? null : new Author(authorId, row.getString("author_nickname"));
    return new InquiryItem(row.getLong("id"), title, author, InquiryStatus.valueOf(row.getString("status")),
        readAssignee(row), readInstant(row, "created_at"), readInstant(row, "answered_at"), row.getBoolean("account_deleted"));
  }

  private static Assignee readAssignee(ResultSet row) throws SQLException {
    Long assigneeId = row.getObject("assignee_id", Long.class);
    return assigneeId == null ? null : new Assignee(assigneeId,
        OperatorRole.valueOf(row.getString("assignee_role")), row.getString("assignee_display_name"));
  }

  private static Instant readInstant(ResultSet row, String columnName) throws SQLException {
    var value = row.getObject(columnName, OffsetDateTime.class);
    return value == null ? null : value.toInstant();
  }

  public record InquiryDetailRow(
      InquiryItem summary,
      String body,
      String publicAnswer,
      String internalMemo,
      Instant assignedAt,
      List<AttachmentItem> attachments
  ) {
  }
}
