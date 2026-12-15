package kkagong.be.domain.admin.repository;

import java.sql.Types;
import java.time.OffsetDateTime;
import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse.Assignee;
import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse.Author;
import kkagong.be.domain.admin.dto.response.AdminInquiryListResponse.InquiryItem;
import kkagong.be.domain.admin.enums.OperatorRole;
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
    var inquiries = jdbc.query("""
        SELECT i.id, i.title, i.status, i.created_at,
            author.guest_id AS author_id, author.nickname AS author_nickname,
            assignee.id AS assignee_id, assignee.role AS assignee_role,
            CASE WHEN assignee.role = 'ADMIN' THEN '관리자' ELSE assignee_guest.nickname END AS assignee_display_name
        FROM inquiry i
        LEFT JOIN guest author ON author.guest_id = i.guest_id
        LEFT JOIN operator_account assignee ON assignee.id = i.assignee_operator_id
        LEFT JOIN guest assignee_guest ON assignee_guest.guest_id = assignee.guest_id
        """ + SEARCH_CONDITIONS + """
        ORDER BY i.id DESC
        LIMIT :limit OFFSET :offset
        """, parameters, (row, index) -> {
      Long authorId = row.getObject("author_id", Long.class);
      Long assigneeId = row.getObject("assignee_id", Long.class);
      var author = authorId == null ? null : new Author(authorId, row.getString("author_nickname"));
      var assignee = assigneeId == null ? null : new Assignee(assigneeId,
          OperatorRole.valueOf(row.getString("assignee_role")), row.getString("assignee_display_name"));
      return new InquiryItem(row.getLong("id"), row.getString("title"), author,
          InquiryStatus.valueOf(row.getString("status")), assignee,
          row.getObject("created_at", OffsetDateTime.class).toInstant());
    });

    // 전체 건수가 필요한 페이지에서는 목록과 같은 검색 조건으로 센다.
    return PageableExecutionUtils.getPage(inquiries, pageable, () -> jdbc.queryForObject("""
        SELECT count(*)
        FROM inquiry i
        LEFT JOIN guest author ON author.guest_id = i.guest_id
        """ + SEARCH_CONDITIONS, parameters, Long.class));
  }
}
