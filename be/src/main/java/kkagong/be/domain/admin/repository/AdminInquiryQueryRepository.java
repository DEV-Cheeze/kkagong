package kkagong.be.domain.admin.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse.Assignee;
import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse.Author;
import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse.InquiryItem;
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
      i.id, i.title, i.status, i.created_at,
      author.guest_id AS author_id, author.nickname AS author_nickname,
      """ + ASSIGNEE_COLUMNS;

  private static final String INQUIRY_WITH_PARTICIPANTS = """
      FROM inquiry i
      LEFT JOIN guest author ON author.guest_id = i.guest_id
      LEFT JOIN operator_account assignee ON assignee.id = i.assignee_operator_id
      LEFT JOIN guest assignee_guest ON assignee_guest.guest_id = assignee.guest_id
      """;

  // 제목·작성자 닉네임은 대소문자를 구분하지 않고 부분 일치, 문의 번호는 정확히 일치시킨다.
  private static final String SEARCH_CONDITIONS = """
      WHERE i.id = COALESCE(:inquiryId, i.id)
        AND (:title = '' OR POSITION(LOWER(:title) IN LOWER(i.title)) > 0)
        AND (:authorNickname = '' OR POSITION(LOWER(:authorNickname) IN LOWER(author.nickname)) > 0)
      """;

  private final NamedParameterJdbcTemplate jdbc;

  public Page<InquiryItem> findInquiries(String title, String authorNickname, Long inquiryId, Pageable pageable) {
    var parameters = new MapSqlParameterSource()
        .addValue("title", title)
        .addValue("authorNickname", authorNickname)
        .addValue("inquiryId", inquiryId, Types.BIGINT)
        .addValue("limit", pageable.getPageSize())
        .addValue("offset", pageable.getOffset());

    // 작성자나 담당자가 없는 문의도 조회하고, 목록에 필요한 표시 정보만 읽는다.
    var inquiries = jdbc.query("SELECT " + INQUIRY_SUMMARY_COLUMNS + INQUIRY_WITH_PARTICIPANTS + SEARCH_CONDITIONS + """
        ORDER BY i.id DESC
        LIMIT :limit OFFSET :offset
        """, parameters, (row, index) -> readInquiryItem(row));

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
    // 관리자 또는 현재 담당자의 요청에서만 문의 본문과 첨부 정보를 같은 DB 조회로 읽는다.
    return jdbc.query("SELECT " + INQUIRY_SUMMARY_COLUMNS + """
        , i.body, i.public_answer, i.internal_memo, i.assigned_at, i.answered_at,
            attachment.id AS attachment_id, attachment.original_filename, attachment.content_type,
            attachment.size_bytes
        """ + INQUIRY_WITH_PARTICIPANTS + """
        LEFT JOIN inquiry_attachment attachment ON attachment.inquiry_id = i.id
        WHERE i.id = :inquiryId
          AND (:administrator OR i.assignee_operator_id = :operatorId)
        ORDER BY attachment.attachment_order
        """, Map.of("inquiryId", inquiryId, "operatorId", operatorId, "administrator", administrator), rows -> {
      if (!rows.next()) {
        return Optional.empty();
      }

      var summary = readInquiryItem(rows);
      String body = rows.getString("body");
      String publicAnswer = rows.getString("public_answer");
      String internalMemo = rows.getString("internal_memo");
      Instant assignedAt = readInstant(rows, "assigned_at");
      Instant answeredAt = readInstant(rows, "answered_at");

      // 첨부가 없는 문의는 빈 목록으로 만들고, 있는 첨부는 등록 순서대로 담는다.
      List<AttachmentItem> attachments = new ArrayList<>();
      do {
        Long attachmentId = rows.getObject("attachment_id", Long.class);
        if (attachmentId != null) {
          attachments.add(new AttachmentItem(attachmentId, rows.getString("original_filename"),
              rows.getString("content_type"), rows.getLong("size_bytes")));
        }
      } while (rows.next());

      return Optional.of(new InquiryDetailRow(summary, body, publicAnswer, internalMemo, assignedAt, answeredAt,
          List.copyOf(attachments)));
    });
  }

  private static InquiryItem readInquiryItem(ResultSet row) throws SQLException {
    Long authorId = row.getObject("author_id", Long.class);
    var author = authorId == null ? null : new Author(authorId, row.getString("author_nickname"));
    return new InquiryItem(row.getLong("id"), row.getString("title"), author,
        InquiryStatus.valueOf(row.getString("status")), readAssignee(row), readInstant(row, "created_at"));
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
      Instant answeredAt,
      List<AttachmentItem> attachments
  ) {
  }
}
